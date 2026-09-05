import { afterEach, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import { mkdtemp, readFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import { createClient } from '@libsql/client';
import { createLocalJWKSet, exportJWK, generateKeyPair, SignJWT } from 'jose';
import { authenticate, type Env } from '../src/auth';
import { handle, type Dependencies } from '../src/index';
import { MAX_BACKUP_BYTES } from '../src/validation';

const env: Env = { WORKOS_CLIENT_ID: 'client_test', WORKOS_ISSUER: 'https://api.workos.com/', WORKOS_ALLOWED_USER_IDS: 'user_alice,user_bob', TURSO_DATABASE_URL: '', TURSO_AUTH_TOKEN: '' };
let key: Awaited<ReturnType<typeof generateKeyPair>>;
let keys: ReturnType<typeof createLocalJWKSet>;
let dependencies: Dependencies;
let folder: string;
const device = randomUUID();
const backup = { format: 'lazarus-backup', version: 2, createdAt: 1000, exercises: [], workouts: [], entries: [], sets: [] };

async function token(subject = 'user_alice', overrides: Record<string, unknown> = {}) {
  return new SignJWT({ sid: 'session_test', ...overrides }).setProtectedHeader({ alg: 'RS256', kid: 'test' })
    .setIssuer('https://api.workos.com/').setSubject(subject).setIssuedAt().setExpirationTime('5m').sign(key.privateKey);
}
async function request(method: string, path: string, subject = 'user_alice', raw?: string, sequence = 1, id = device) {
  return handle(new Request(`https://backup.example${path}`, {
    method, headers: { Authorization: `Bearer ${await token(subject)}`, 'Content-Type': 'application/json', 'X-Device-Id': id, 'X-Device-Name': encodeURIComponent('Test phone'), 'X-Backup-Sequence': String(sequence) }, body: raw,
  }), env, dependencies);
}

beforeAll(async () => {
  key = await generateKeyPair('RS256', { extractable: true });
  keys = createLocalJWKSet({ keys: [{ ...await exportJWK(key.publicKey), kid: 'test', alg: 'RS256' }] });
});
beforeEach(async () => {
  folder = await mkdtemp(join(tmpdir(), 'lazarus-cloud-'));
  const url = `file:${join(folder, 'test.db')}`;
  const db = createClient({ url });
  await db.executeMultiple(await readFile(new URL('../schema.sql', import.meta.url), 'utf8'));
  db.close();
  dependencies = { authenticate: (req, config) => authenticate(req, config, keys), database: () => createClient({ url }) };
});
afterEach(async () => { await rm(folder, { recursive: true, force: true }); });

describe('private versioned backups', () => {
  it('rejects missing authentication and unapproved accounts', async () => {
    expect((await handle(new Request('https://backup.example/v1/backups'), env, dependencies)).status).toBe(401);
    expect((await request('GET', '/v1/backups', 'user_stranger')).status).toBe(403);
  });
  it('validates signatures, issuer, expiry, and optional audience', async () => {
    const invalid = await new SignJWT({ sid: 's', sub: 'user_alice' }).setProtectedHeader({ alg: 'RS256', kid: 'test' }).setIssuer('https://wrong.example').setIssuedAt().setExpirationTime('5m').sign(key.privateKey);
    const expired = await new SignJWT({ sid: 's', sub: 'user_alice' }).setProtectedHeader({ alg: 'RS256', kid: 'test' }).setIssuer(env.WORKOS_ISSUER).setIssuedAt().setExpirationTime(1).sign(key.privateKey);
    for (const bearer of [invalid, expired, await token('user_alice', { aud: 'different-client' }), 'malformed']) {
      expect((await handle(new Request('https://backup.example/v1/backups', { headers: { Authorization: `Bearer ${bearer}` } }), env, dependencies)).status).toBe(401);
    }
  });
  it('accepts the existing client-scoped native issuer but rejects another client scope', async () => {
    for (const [client, status] of [['client_test', 200], ['client_other', 401]] as const) {
      const bearer = await new SignJWT({ sid: 's', sub: 'user_alice' }).setProtectedHeader({ alg: 'RS256', kid: 'test' })
        .setIssuer(`https://api.workos.com/user_management/${client}`).setIssuedAt().setExpirationTime('5m').sign(key.privateKey);
      expect((await handle(new Request('https://backup.example/v1/account', { headers: { Authorization: `Bearer ${bearer}` } }), env, dependencies)).status).toBe(status);
    }
  });
  it('limits device registrations and never trusts an owner field in a backup', async () => {
    for (let i = 0; i < 5; i++) {
      expect((await request('PUT', `/v1/backups/${randomUUID()}`, 'user_alice', JSON.stringify({ ...backup, owner: 'client_test:user_bob' }), 1, randomUUID())).status).toBe(201);
    }
    expect((await request('PUT', `/v1/backups/${randomUUID()}`, 'user_alice', JSON.stringify(backup), 1, randomUUID())).status).toBe(409);
    expect(await (await request('GET', '/v1/backups', 'user_bob')).json()).toEqual({ backups: [] });
  });
  it('round-trips bytes and refuses cross-account access', async () => {
    const id = randomUUID();
    const raw = JSON.stringify(backup, null, 2);
    const saved = await request('PUT', `/v1/backups/${id}`, 'user_alice', raw);
    expect(saved.status).toBe(201);
    const metadata = await saved.json() as { backup: { sha256: string } };
    const downloaded = await request('GET', `/v1/backups/${id}`);
    expect(await downloaded.text()).toBe(raw);
    expect(downloaded.headers.get('X-Backup-Sha256')).toBe(metadata.backup.sha256);
    expect((await request('GET', `/v1/backups/${id}`, 'user_bob')).status).toBe(404);
    expect(await (await request('GET', '/v1/backups', 'user_bob')).json()).toEqual({ backups: [] });
  });
  it('is idempotent and rejects reuse of an ID with different data', async () => {
    const id = randomUUID();
    const raw = JSON.stringify(backup);
    expect((await request('PUT', `/v1/backups/${id}`, 'user_alice', raw)).status).toBe(201);
    expect((await request('PUT', `/v1/backups/${id}`, 'user_alice', raw)).status).toBe(200);
    expect((await request('PUT', `/v1/backups/${id}`, 'user_alice', JSON.stringify({ ...backup, createdAt: 2000 }))).status).toBe(409);
  });
  it('retains ten snapshots per device without deleting another device history', async () => {
    const first = randomUUID();
    const other = randomUUID();
    expect((await request('PUT', `/v1/backups/${other}`, 'user_alice', JSON.stringify(backup), 1, randomUUID())).status).toBe(201);
    for (let seq = 1; seq <= 12; seq++) {
      expect((await request('PUT', `/v1/backups/${seq === 1 ? first : randomUUID()}`, 'user_alice', JSON.stringify(backup), seq)).status).toBe(201);
    }
    const list = await (await request('GET', '/v1/backups')).json() as { backups: { deviceId: string }[] };
    expect(list.backups.filter(b => b.deviceId === device)).toHaveLength(10);
    expect(list.backups).toHaveLength(11);
    expect((await request('GET', `/v1/backups/${first}`)).status).toBe(404);
    expect((await request('GET', `/v1/backups/${other}`)).status).toBe(200);
    expect((await request('PUT', `/v1/backups/${first}`, 'user_alice', JSON.stringify(backup), 1)).status).toBe(409);
  });
  it('rejects malformed, invalid-reference, and oversized backups', async () => {
    const bad = { ...backup, sets: [{ id: 's', entryId: 'missing' }] };
    for (const raw of ['not JSON', JSON.stringify({ ...backup, version: 99 }), JSON.stringify(bad)]) {
      expect((await request('PUT', `/v1/backups/${randomUUID()}`, 'user_alice', raw)).status).toBe(400);
    }
    expect((await request('PUT', `/v1/backups/${randomUUID()}`, 'user_alice', ' '.repeat(MAX_BACKUP_BYTES + 1))).status).toBe(413);
  });
});
