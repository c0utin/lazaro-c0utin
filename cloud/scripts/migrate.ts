import { readFile } from 'node:fs/promises';
import { createClient } from '@libsql/client/web';

const url = process.env.TURSO_DATABASE_URL;
const authToken = process.env.TURSO_AUTH_TOKEN;
if (!url || !authToken) throw new Error('Set TURSO_DATABASE_URL and TURSO_AUTH_TOKEN in your environment.');
const client = createClient({ url, authToken });
try {
  await client.executeMultiple(await readFile(new URL('../schema.sql', import.meta.url), 'utf8'));
  console.log('Cloud backup tables are ready. Existing snapshots were preserved.');
} finally { client.close(); }
