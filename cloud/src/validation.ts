import { ApiError } from './errors';

export const MAX_BACKUP_BYTES = 5 * 1024 * 1024;
export const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
type Row = Record<string, unknown>;

function requireValue(condition: unknown): asserts condition {
  if (!condition) throw new ApiError(400, 'invalid_backup', 'The file is not a supported Lazarus backup.');
}
function object(value: unknown): value is Row { return value !== null && typeof value === 'object' && !Array.isArray(value); }
function text(value: unknown, max: number): value is string { return typeof value === 'string' && value.length <= max; }
function date(value: unknown): value is number { return typeof value === 'number' && Number.isSafeInteger(value) && value > 0 && value <= 253402300799999; }
function optionalDate(value: unknown) { return value === undefined || value === null || date(value); }
function position(value: unknown) { return Number.isSafeInteger(value) && Number(value) >= 0; }
function rows(value: unknown, max: number): Row[] {
  requireValue(Array.isArray(value) && value.length <= max && value.every(object));
  const ids = new Set();
  for (const row of value) {
    requireValue(text(row.id, 128) && row.id.trim() && !ids.has(row.id));
    ids.add(row.id);
    requireValue(row.convexSourceJson == null || text(row.convexSourceJson, 32768));
  }
  return value;
}

export async function readBounded(request: Request): Promise<string> {
  if (Number(request.headers.get('Content-Length')) > MAX_BACKUP_BYTES) throw new ApiError(413, 'too_large', 'Cloud backups are limited to 5 MB. Use file export for larger backups.');
  if (!request.body) throw new ApiError(400, 'missing_body', 'A backup is required.');
  const reader = request.body.getReader();
  const chunks: Uint8Array[] = [];
  let size = 0;
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      size += value.byteLength;
      if (size > MAX_BACKUP_BYTES) {
        await reader.cancel();
        throw new ApiError(413, 'too_large', 'Cloud backups are limited to 5 MB. Use file export for larger backups.');
      }
      chunks.push(value);
    }
  } finally { reader.releaseLock(); }
  const bytes = new Uint8Array(size);
  let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
  try { return new TextDecoder('utf-8', { fatal: true }).decode(bytes); }
  catch { throw new ApiError(400, 'invalid_utf8', 'The backup must be UTF-8 JSON.'); }
}

export function inspectBackup(raw: string) {
  let backup: unknown;
  try { backup = JSON.parse(raw); } catch { throw new ApiError(400, 'invalid_json', 'The backup is not valid JSON.'); }
  requireValue(object(backup) && backup.format === 'lazarus-backup' && (backup.version === 1 || backup.version === 2) && date(backup.createdAt));
  const exercises = rows(backup.exercises, 10000);
  const workouts = rows(backup.workouts, 20000);
  const entries = rows(backup.entries, 100000);
  const sets = rows(backup.sets, 200000);
  const exerciseIds = new Set(exercises.map(r => r.id));
  const workoutIds = new Set(workouts.map(r => r.id));
  const entryIds = new Set(entries.map(r => r.id));
  requireValue(workouts.filter(r => r.completedAt == null).length <= 1);
  requireValue(exercises.every(r => text(r.name, 100) && r.name.trim() && text(r.muscle, 100) && optionalDate(r.createdAt) && optionalDate(r.updatedAt)));
  requireValue(workouts.every(r => text(r.title, 100) && date(r.startedAt) && optionalDate(r.completedAt) && (r.completedAt == null || Number(r.completedAt) >= Number(r.startedAt)) && optionalDate(r.restEndsAt) && (r.notes == null || text(r.notes, 10000))));
  requireValue(entries.every(r => workoutIds.has(r.workoutId) && exerciseIds.has(r.exerciseId) && position(r.position) && optionalDate(r.createdAt)));
  requireValue(new Set(entries.map(r => JSON.stringify([r.workoutId, r.exerciseId]))).size === entries.length);
  requireValue(sets.every(r => {
    if (!entryIds.has(r.entryId) || !position(r.position) || !optionalDate(r.createdAt) || !text(r.weight, 12) || !text(r.reps, 12) || !text(r.rir, 12) || typeof r.completed !== 'boolean' || typeof r.warmup !== 'boolean') return false;
    if (!r.completed) return true;
    const kg = Number(r.weight.replace(',', '.'));
    return r.weight.trim() !== '' && Number.isFinite(kg) && kg >= 0 && kg <= 2000 && /^\d+$/.test(r.reps) && Number(r.reps) >= 1 && Number(r.reps) <= 1000 && (r.rir === '' || (/^\d+$/.test(r.rir) && Number(r.rir) <= 10));
  }));
  return { createdAt: backup.createdAt, version: backup.version, workoutCount: workouts.length, exerciseCount: exercises.length, setCount: sets.length };
}

export async function digest(raw: string) {
  const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(raw));
  return [...new Uint8Array(hash)].map(byte => byte.toString(16).padStart(2, '0')).join('');
}
