import { createClient, type Client, type Row } from '@libsql/client/web';
import { authenticate, type Env } from './auth';
import { ApiError, json } from './errors';
import { digest, inspectBackup, readBounded, UUID } from './validation';

const COLUMNS = 'id, device_id, device_name, sequence, uploaded_at, backup_created_at, format_version, workout_count, exercise_count, set_count, byte_count, sha256';
function summary(row: Row) {
  return {
    id: row.id, deviceId: row.device_id, deviceName: row.device_name,
    sequence: Number(row.sequence), uploadedAt: Number(row.uploaded_at), createdAt: Number(row.backup_created_at),
    version: Number(row.format_version), workoutCount: Number(row.workout_count), exerciseCount: Number(row.exercise_count),
    setCount: Number(row.set_count), byteCount: Number(row.byte_count), sha256: row.sha256,
  };
}

export interface Dependencies {
  authenticate: (request: Request, env: Env) => Promise<string>;
  database: (env: Env) => Client;
}
const defaults: Dependencies = {
  authenticate,
  database: env => {
    if (!env.TURSO_AUTH_TOKEN || !/^(libsql|https):\/\//.test(env.TURSO_DATABASE_URL)) throw new ApiError(503, 'not_configured', 'Cloud storage is not configured.');
    return createClient({ url: env.TURSO_DATABASE_URL, authToken: env.TURSO_AUTH_TOKEN });
  },
};

export async function handle(request: Request, env: Env, dependencies: Dependencies = defaults): Promise<Response> {
  try {
    const path = new URL(request.url).pathname;
    if (path === '/health' && request.method === 'GET') return json({ service: 'lazarus-cloud-backup', protocol: 1 });
    const owner = await dependencies.authenticate(request, env);
    if (path === '/v1/account' && request.method === 'GET') return json({ owner });
    const db = dependencies.database(env);
    try {
      if (path === '/v1/backups' && request.method === 'GET') {
        const result = await db.execute({ sql: `SELECT ${COLUMNS} FROM snapshots WHERE owner = ? ORDER BY uploaded_at DESC, sequence DESC LIMIT 50`, args: [owner] });
        return json({ backups: result.rows.map(summary) });
      }
      if (path === '/v1/agent-sets' && request.method === 'GET') {
        const afterText = new URL(request.url).searchParams.get('after') ?? '0';
        if (!/^\d{1,15}$/.test(afterText)) throw new ApiError(400, 'invalid_cursor', 'Invalid cursor.');
        const result = await db.execute({
          sql: 'SELECT seq, id, exercise_id, exercise_name, muscle, weight, reps, rir, performed_at FROM agent_sets WHERE owner = ? AND seq > ? ORDER BY seq LIMIT 500',
          args: [owner, Number(afterText)],
        });
        return json({ sets: result.rows.map(row => ({
          seq: Number(row.seq), id: row.id, exerciseId: row.exercise_id, exerciseName: row.exercise_name, muscle: row.muscle,
          weight: row.weight, reps: row.reps, rir: row.rir, performedAt: Number(row.performed_at),
        })) });
      }
      const id = /^\/v1\/backups\/([^/]+)$/.exec(path)?.[1];
      if (!id || !UUID.test(id)) throw new ApiError(404, 'not_found', 'Backup not found.');
      if (request.method === 'GET') {
        const result = await db.execute({ sql: 'SELECT backup_json, sha256 FROM snapshots WHERE owner = ? AND id = ?', args: [owner, id] });
        if (!result.rows.length) throw new ApiError(404, 'not_found', 'Backup not found.');
        return new Response(String(result.rows[0].backup_json), { headers: {
          'Content-Type': 'application/json', 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff',
          'X-Backup-Sha256': String(result.rows[0].sha256),
        } });
      }
      if (request.method !== 'PUT') throw new ApiError(405, 'method_not_allowed', 'Method not allowed.');
      if (request.headers.get('Content-Type')?.split(';')[0].trim() !== 'application/json') throw new ApiError(415, 'content_type', 'Send application/json.');
      const deviceId = request.headers.get('X-Device-Id') ?? '';
      const sequenceText = request.headers.get('X-Backup-Sequence') ?? '';
      const sequence = Number(sequenceText);
      let deviceName: string;
      try { deviceName = decodeURIComponent(request.headers.get('X-Device-Name') ?? ''); }
      catch { throw new ApiError(400, 'invalid_device', 'Invalid device name.'); }
      if (!UUID.test(deviceId) || !/^\d+$/.test(sequenceText) || !Number.isSafeInteger(sequence) || sequence < 1 || !deviceName.trim() || deviceName.length > 80 || /[\x00-\x1f]/.test(deviceName)) {
        throw new ApiError(400, 'invalid_device', 'Invalid device ID, name, or backup sequence.');
      }
      const raw = await readBounded(request);
      const backup = inspectBackup(raw);
      const sha256 = await digest(raw);
      const bytes = new TextEncoder().encode(raw).byteLength;
      const tx = await db.transaction('write');
      try {
        const existing = await tx.execute({ sql: `SELECT ${COLUMNS} FROM snapshots WHERE owner = ? AND id = ?`, args: [owner, id] });
        if (existing.rows.length) {
          const row = existing.rows[0];
          if (row.device_id !== deviceId || Number(row.sequence) !== sequence || row.sha256 !== sha256) throw new ApiError(409, 'idempotency_conflict', 'This backup ID was already used for different data.');
          await tx.commit();
          return json({ backup: summary(row) });
        }
        const device = await tx.execute({ sql: 'SELECT last_sequence FROM devices WHERE owner = ? AND device_id = ?', args: [owner, deviceId] });
        if (!device.rows.length) {
          const count = await tx.execute({ sql: 'SELECT COUNT(*) AS count FROM devices WHERE owner = ?', args: [owner] });
          if (Number(count.rows[0].count) >= 5) throw new ApiError(409, 'device_limit', 'This account has reached its five-device limit. Contact the server administrator.');
          await tx.execute({ sql: 'INSERT INTO devices(owner, device_id, name, last_sequence) VALUES (?, ?, ?, 0)', args: [owner, deviceId, deviceName] });
        } else if (sequence <= Number(device.rows[0].last_sequence)) {
          // Keep the high-water mark after retention removes an old snapshot.
          // A late retry can never resurrect stale data as the newest backup.
          throw new ApiError(409, 'obsolete_backup', 'A newer backup from this device is already stored.');
        }
        const uploadedAt = Date.now();
        await tx.execute({
          sql: 'INSERT INTO snapshots(owner,id,device_id,device_name,sequence,uploaded_at,backup_created_at,format_version,workout_count,exercise_count,set_count,byte_count,sha256,backup_json) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)',
          args: [owner, id, deviceId, deviceName, sequence, uploadedAt, backup.createdAt, backup.version, backup.workoutCount, backup.exerciseCount, backup.setCount, bytes, sha256, raw],
        });
        await tx.execute({ sql: 'UPDATE devices SET last_sequence = ?, name = ? WHERE owner = ? AND device_id = ?', args: [sequence, deviceName, owner, deviceId] });
        await tx.execute({ sql: 'DELETE FROM snapshots WHERE owner = ? AND device_id = ? AND id NOT IN (SELECT id FROM snapshots WHERE owner = ? AND device_id = ? ORDER BY sequence DESC LIMIT 10)', args: [owner, deviceId, owner, deviceId] });
        const result = await tx.execute({ sql: `SELECT ${COLUMNS} FROM snapshots WHERE owner = ? AND id = ?`, args: [owner, id] });
        await tx.commit();
        return json({ backup: summary(result.rows[0]) }, 201);
      } finally { tx.close(); }
    } finally { db.close(); }
  } catch (error) {
    if (error instanceof ApiError) return json({ error: error.code, message: error.message }, error.status);
    // Never echo database errors, bearer tokens, or backup contents into responses/logs.
    return json({ error: 'unavailable', message: 'Cloud storage is temporarily unavailable. Your local data is unchanged.' }, 503);
  }
}

export default { fetch: (request: Request, env: Env) => handle(request, env) };
