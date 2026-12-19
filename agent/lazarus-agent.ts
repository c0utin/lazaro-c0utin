#!/usr/bin/env bun
// Lazarus agent CLI: lets a personal agent log sets and read training data.
// It writes append-only rows to the agent_sets table in the same Turso database
// the phone syncs with (app: Backup > Agent sync), and reads the phone's data from
// its latest snapshot there.
// No server of its own, no dependencies. Every command prints one JSON object.
import { appendFileSync, existsSync, mkdirSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { join } from 'node:path';

const HELP = `lazarus-agent: log gym sets for the Lazarus app. Prints JSON.

  exercises                              exercise names from the phone
  log <exercise> <kg|bw> <reps> [--sets N] [--rir N]
                                         log sets (bw = bodyweight, 0 kg)
  today [--date YYYY-MM-DD]              sessions, sets and volume for the day
  last [exercise]                        last session, or last time you did an exercise
  pr [exercise]                          best estimated 1RM set, heaviest weight, most reps
  sync                                   push queued sets, refresh the phone snapshot
  guide                                  how to use Lazarus well (read this first)
  mcp                                    run as a local MCP server over stdio (no network server)

Exercise names match case-insensitively; a partial name works when only one
exercise contains all its words ("bench" -> "Barbell bench press").

Environment:
  LAZARUS_TURSO_URL     Turso database URL (the same one entered in the app)
  LAZARUS_TURSO_TOKEN   Turso token for that database
  LAZARUS_AGENT_HOME    optional; queue and cache directory (default ~/.lazarus-agent)
  TZ                    your timezone, e.g. America/Sao_Paulo (sets the day boundary)
These can also live in $LAZARUS_AGENT_HOME/env (KEY=value lines); agent/install.sh writes it.`;

const GUIDE = `# Lazarus: guide for the agent

You keep your user's gym training log. They train with the Lazarus Android app; you
log sets for them from voice notes, chat and photos, and answer questions about their
training. Every tool returns JSON with "ok". Never invent numbers: read them from the tools.

## How the data works
- The phone is the source of truth. It syncs with a private Turso database.
- You can only ADD sets. You cannot edit or delete anything; send the user to the app for fixes.
- Your sets land in a finished "Muse" workout for that day on the phone, the next time it syncs
  (when the app opens, after a workout, or on Backup > Agent sync > Sync now).
- You see the phone's workouts after the phone syncs. Your own sets show immediately.
- Offline is fine: "queued": true means the set is saved locally and pushed on the next command.
- Logging the same set twice creates two sets. Do not retry a log that returned "ok": true.

## Logging
- Units are kg and reps. Convert pounds: kg = lb x 0.4536, rounded to the nearest 0.5.
- Bodyweight exercises: weight "bw". Weighted dips or pull-ups: log the added weight.
- RIR (reps in reserve) is optional, 0-10. RPE converts as RIR = 10 - RPE.
- Do not log warm-ups unless asked; the app keeps warm-ups out of stats and you cannot mark them.
- Read speech carefully:
  "bench 80 for 8"           -> exercise bench, 80 kg, 8 reps, 1 set
  "3 sets of 8 at 80"        -> 80 kg, 8 reps, --sets 3
  "3x8 80"                   -> 80 kg, 8 reps, --sets 3
  "100 for 5, 5 and 4"       -> two calls: 100 x 5 --sets 2, then 100 x 4
  "pull-ups, 12, 10, 9"      -> bw x 12, bw x 10, bw x 9
  "squat 140 for 3, 2 left"  -> 140 kg, 3 reps, --rir 2
- Photos (whiteboard, notebook, screenshot): read every line, log each one, then report
  what you logged. Ask about anything unreadable instead of guessing.
- Exercise names: call exercises once per conversation and map what the user says to one
  exact name. Partial names work when unambiguous ("bench" -> "Barbell bench press").
  If the tool says ambiguous or unknown, ask the user. New exercises are created in the app.

## Answering
- "What did I do today / on <date>?"  -> today (date YYYY-MM-DD)
- "What did I do last time on X?"    -> last with the exercise, to suggest today's target
- "What's my PR / best?"             -> pr (best estimated 1RM set, heaviest weight, most reps)
- Estimated 1RM uses Epley: weight x (1 + reps / 30).
- When a log returns "pr": true, tell the user, with e1rm and previous_best_e1rm.
- Keep replies short: what you logged, any PR, anything queued.

## Problems
- "No exercises yet": the phone has never synced. Ask the user to open Backup > Agent sync > Connect.
- "Turso rejected" or missing env: tell the user the token or URL needs fixing on this machine.
- Results look stale: run sync, then ask the user to open the app so the phone syncs too.
`;

type Value = string | number | null;
type Row = Record<string, Value>;
type AgentSet = { id: string; exercise_id: string; exercise_name: string; muscle: string; weight: string; reps: string; rir: string; performed_at: number };
type Exercise = { id: string; name: string; muscle: string };
type Backup = {
  exercises: Exercise[];
  workouts: { id: string; title: string; startedAt: number; completedAt?: number | null }[];
  entries: { id: string; workoutId: string; exerciseId: string; position: number }[];
  sets: { id: string; entryId: string; position: number; weight: string; reps: string; rir: string; warmup: boolean; completed: boolean; createdAt?: number | null }[];
};
type Cache = { owner: string; snapshotUploadedAt: number | null; backup: Backup; agentSets: AgentSet[]; refreshedAt: number };

class Offline extends Error {}
class Fail extends Error {}

const home = process.env.LAZARUS_AGENT_HOME || join(homedir(), '.lazarus-agent');
// Settings written by agent/install.sh; real environment variables take precedence.
if (existsSync(join(home, 'env'))) {
  for (const line of readFileSync(join(home, 'env'), 'utf8').split('\n')) {
    const match = /^\s*([A-Z_][A-Z0-9_]*)=(.*)$/.exec(line);
    if (match && !process.env[match[1]]) process.env[match[1]] = match[2].trim();
  }
}
const pendingPath = join(home, 'pending.jsonl');
const flushingPath = join(home, 'pending.flushing.jsonl');
const cachePath = join(home, 'cache.json');

//
// Turso over HTTP (/v2/pipeline), so the agent needs nothing but fetch.
//

async function query(statements: { sql: string; args?: Value[] }[]): Promise<Row[][]> {
  const base = process.env.LAZARUS_TURSO_URL;
  const token = process.env.LAZARUS_TURSO_TOKEN;
  if (!base || !token) throw new Fail('Set LAZARUS_TURSO_URL and LAZARUS_TURSO_TOKEN (the Turso database the app syncs with).');
  const url = base.replace(/^libsql:\/\//, 'https://').replace(/\/$/, '') + '/v2/pipeline';
  const toArg = (v: Value) => v === null ? { type: 'null' } : typeof v === 'number' ? { type: 'integer', value: String(Math.trunc(v)) } : { type: 'text', value: v };
  let response: Response;
  try {
    response = await fetch(url, {
      method: 'POST', signal: AbortSignal.timeout(10_000),
      headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ requests: [...statements.map(s => ({ type: 'execute', stmt: { sql: s.sql, args: (s.args ?? []).map(toArg) } })), { type: 'close' }] }),
    });
  } catch (error) { throw new Offline(`Turso unreachable: ${(error as Error).message}`); }
  if (response.status >= 500 || response.status === 429) throw new Offline(`Turso unavailable (HTTP ${response.status})`);
  if (!response.ok) throw new Fail(`Turso rejected the request (HTTP ${response.status}). Check LAZARUS_TURSO_URL and LAZARUS_TURSO_TOKEN.`);
  const body = await response.json() as { results: { type: string; error?: { message: string }; response?: { result: { cols: { name: string }[]; rows: { type: string; value?: string | number }[][] } } }[] };
  return body.results.slice(0, statements.length).map(r => {
    if (r.type !== 'ok') throw new Fail(`Turso error: ${r.error?.message ?? 'unknown'}`);
    const { cols, rows } = r.response!.result;
    return rows.map(row => Object.fromEntries(row.map((cell, i) => [cols[i].name,
      cell.type === 'null' ? null : cell.type === 'integer' || cell.type === 'float' ? Number(cell.value) : String(cell.value)])));
  });
}

// The phone and the agent share one personal database and the owner "personal" (TursoSync.OWNER).
async function owner(): Promise<string> {
  return process.env.LAZARUS_OWNER || 'personal';
}

//
// Offline queue and cache. A set is either in Turso or in pending.jsonl, never neither.
//

function readJsonl(path: string): AgentSet[] {
  if (!existsSync(path)) return [];
  return readFileSync(path, 'utf8').split('\n').filter(Boolean).flatMap(line => { try { return [JSON.parse(line)]; } catch { return []; } });
}
function pending() { return [...readJsonl(flushingPath), ...readJsonl(pendingPath)]; }
function queue(sets: AgentSet[]) {
  mkdirSync(home, { recursive: true });
  appendFileSync(pendingPath, sets.map(s => JSON.stringify(s) + '\n').join(''));
}

async function insert(ownerId: string, sets: AgentSet[]) {
  if (!sets.length) return;
  await query([{
    sql: 'INSERT OR IGNORE INTO agent_sets (owner, id, exercise_id, exercise_name, muscle, weight, reps, rir, performed_at, created_at) VALUES '
      + sets.map(() => '(?, ?, ?, ?, ?, ?, ?, ?, ?, ?)').join(', '),
    args: sets.flatMap(s => [ownerId, s.id, s.exercise_id, s.exercise_name, s.muscle, s.weight, s.reps, s.rir, s.performed_at, Date.now()]),
  }]);
}

// Rename first so a set queued meanwhile lands in a fresh file; a crash leaves
// the renamed file to replay, and INSERT OR IGNORE makes replays harmless.
async function flush(ownerId: string): Promise<number> {
  if (!existsSync(flushingPath)) {
    if (!existsSync(pendingPath)) return 0;
    renameSync(pendingPath, flushingPath);
  }
  const sets = readJsonl(flushingPath);
  for (let i = 0; i < sets.length; i += 100) await insert(ownerId, sets.slice(i, i + 100));
  rmSync(flushingPath);
  return sets.length;
}

async function refresh(ownerId: string): Promise<Cache> {
  const [snapshots, agentSets] = await query([
    { sql: 'SELECT uploaded_at, backup_json FROM snapshots WHERE owner = ? ORDER BY uploaded_at DESC, sequence DESC LIMIT 1', args: [ownerId] },
    { sql: 'SELECT id, exercise_id, exercise_name, muscle, weight, reps, rir, performed_at FROM agent_sets WHERE owner = ? ORDER BY seq', args: [ownerId] },
  ]);
  const cache: Cache = {
    owner: ownerId,
    snapshotUploadedAt: snapshots[0] ? Number(snapshots[0].uploaded_at) : null,
    backup: snapshots[0] ? JSON.parse(String(snapshots[0].backup_json)) : { exercises: [], workouts: [], entries: [], sets: [] },
    agentSets: agentSets as unknown as AgentSet[],
    refreshedAt: Date.now(),
  };
  mkdirSync(home, { recursive: true });
  writeFileSync(cachePath + '.tmp', JSON.stringify(cache));
  renameSync(cachePath + '.tmp', cachePath);
  return cache;
}

// Online: flush the queue, then read fresh data. Offline: the last cached copy.
async function load(): Promise<{ cache: Cache; offline: string | null; pushed: number }> {
  try {
    const ownerId = await owner();
    const pushed = await flush(ownerId);
    return { cache: await refresh(ownerId), offline: null, pushed };
  } catch (error) {
    if (!(error instanceof Offline)) throw error;
    if (!existsSync(cachePath)) throw new Fail(`${error.message}, and nothing is cached yet. Run sync once while online.`);
    return { cache: JSON.parse(readFileSync(cachePath, 'utf8')), offline: error.message, pushed: 0 };
  }
}

//
// One merged view: the phone's snapshot plus agent sets the phone has not imported yet.
//

type Done = { id: string; exercise: string; weight: number; reps: number; rir: string; time: number; session: string; title: string };

function day(time: number) { return new Intl.DateTimeFormat('en-CA', { year: 'numeric', month: '2-digit', day: '2-digit' }).format(time); }
const kg = (w: string) => Number(w.replace(',', '.'));
const e1rm = (w: number, r: number) => w <= 0 || r <= 0 ? 0 : r === 1 ? w : w * (1 + r / 30);
const round1 = (n: number) => Math.round(n * 10) / 10;

function merged(cache: Cache): Done[] {
  const { backup } = cache;
  const exercises = new Map(backup.exercises.map(e => [e.id, e.name]));
  const workouts = new Map(backup.workouts.map(w => [w.id, w]));
  const entries = new Map(backup.entries.map(e => [e.id, e]));
  const out: Done[] = [];
  for (const s of backup.sets) {
    if (!s.completed || s.warmup) continue;
    const entry = entries.get(s.entryId); const workout = entry && workouts.get(entry.workoutId);
    if (!entry || !workout) continue;
    out.push({ id: s.id, exercise: exercises.get(entry.exerciseId) ?? '?', weight: kg(s.weight), reps: Number(s.reps), rir: s.rir,
      time: s.createdAt ?? workout.startedAt, session: workout.id, title: workout.title });
  }
  const seen = new Set(backup.sets.map(s => s.id));
  for (const s of [...cache.agentSets, ...pending()]) {
    if (seen.has(s.id)) continue;
    seen.add(s.id);
    out.push({ id: s.id, exercise: s.exercise_name, weight: kg(s.weight), reps: Number(s.reps), rir: s.rir, time: s.performed_at,
      session: `muse-${day(s.performed_at)}`, title: 'Muse' });
  }
  return out.sort((a, b) => a.time - b.time);
}

function sessions(sets: Done[]) {
  const bySession = new Map<string, Done[]>();
  for (const s of sets) bySession.set(s.session, [...(bySession.get(s.session) ?? []), s]);
  return [...bySession.values()].map(list => {
    const byExercise = new Map<string, Done[]>();
    for (const s of list) byExercise.set(s.exercise, [...(byExercise.get(s.exercise) ?? []), s]);
    const exercises = [...byExercise].map(([name, xs]) => ({
      name, sets: xs.map(s => ({ weight: s.weight, reps: s.reps, ...(s.rir ? { rir: Number(s.rir) } : {}) })),
      volume: round1(xs.reduce((t, s) => t + s.weight * s.reps, 0)), best_e1rm: round1(Math.max(...xs.map(s => e1rm(s.weight, s.reps)))),
    }));
    return { id: list[0].session, title: list[0].title, date: day(list[0].time), exercises,
      sets: list.length, volume: round1(exercises.reduce((t, e) => t + e.volume, 0)) };
  });
}

function records(sets: Done[]) {
  const best = new Map<string, { exercise: string; weight: number; reps: number; e1rm: number; date: string; heaviest_weight: number; max_reps: number }>();
  for (const s of sets) {
    const r = best.get(s.exercise) ?? { exercise: s.exercise, weight: 0, reps: 0, e1rm: 0, date: '', heaviest_weight: 0, max_reps: 0 };
    const e = e1rm(s.weight, s.reps);
    if (e > r.e1rm) Object.assign(r, { weight: s.weight, reps: s.reps, e1rm: round1(e), date: day(s.time) });
    r.heaviest_weight = Math.max(r.heaviest_weight, s.weight);
    r.max_reps = Math.max(r.max_reps, s.reps);
    best.set(s.exercise, r);
  }
  return [...best.values()].sort((a, b) => a.exercise.localeCompare(b.exercise));
}

function resolve(cache: Cache, name: string): Exercise {
  const all = cache.backup.exercises;
  if (!all.length) throw new Fail('No exercises yet: the phone has not synced. In the app: Backup > Agent sync > Connect, then run sync here.');
  const exact = all.find(e => e.name.toLowerCase() === name.toLowerCase());
  if (exact) return exact;
  const words = name.toLowerCase().split(/\s+/).filter(Boolean);
  const matches = all.filter(e => words.every(w => e.name.toLowerCase().includes(w)));
  if (matches.length === 1) return matches[0];
  const similar = (matches.length ? matches : all.filter(e => words.some(w => w.length >= 3 && e.name.toLowerCase().includes(w)))).map(e => e.name);
  throw new Fail(`${matches.length ? 'Ambiguous' : 'Unknown'} exercise "${name}". Similar: [${similar.join(', ')}]. `
    + 'Use a name from `lazarus-agent exercises`; new exercises are created in the app.');
}

//
// Commands
//

function flags(args: string[]) {
  const positional: string[] = []; const named: Record<string, string> = {};
  for (let i = 0; i < args.length; i++) {
    if (args[i].startsWith('--')) named[args[i].slice(2)] = args[++i] ?? '';
    else positional.push(args[i]);
  }
  return { positional, named };
}
function int(value: string, label: string, min: number, max: number) {
  if (!/^\d+$/.test(value) || Number(value) < min || Number(value) > max) throw new Fail(`${label} must be a whole number from ${min} to ${max}.`);
  return Number(value);
}

async function run(argv: string[]): Promise<Record<string, unknown>> {
  const [command = 'help', ...rest] = argv;
  const { positional, named } = flags(rest);
  if (command === 'help' || command === '--help' || command === '-h') return { help: HELP };
  if (command === 'guide') return { help: GUIDE };

  if (command === 'log') {
    if (positional.length !== 3) throw new Fail('Usage: log <exercise> <kg|bw> <reps> [--sets N] [--rir N]');
    const [name, weightText, repsText] = positional;
    const bw = weightText.toLowerCase() === 'bw';
    const weight = bw ? 0 : Number(weightText.replace(',', '.').replace(/kg$/i, ''));
    if (!bw && (!/^\d+([.,]\d+)?(kg)?$/i.test(weightText) || weight > 2000)) throw new Fail(`Invalid weight "${weightText}": use kg from 0 to 2000 (like 82.5), or bw.`);
    const reps = int(repsText, 'Reps', 1, 1000);
    const count = named.sets === undefined ? 1 : int(named.sets, '--sets', 1, 20);
    const rir = named.rir === undefined ? '' : String(int(named.rir, '--rir', 0, 10));
    const { cache, offline } = await load();
    const exercise = resolve(cache, name);
    const previous = records(merged(cache).filter(s => s.exercise === exercise.name))[0];
    const now = Date.now();
    const sets: AgentSet[] = Array.from({ length: count }, (_, i) => ({
      id: crypto.randomUUID(), exercise_id: exercise.id, exercise_name: exercise.name, muscle: exercise.muscle,
      weight: String(weight), reps: String(reps), rir, performed_at: now + i,
    }));
    let queued = offline !== null;
    if (!queued) {
      try { await insert(cache.owner, sets); }
      catch (error) { if (!(error instanceof Offline)) throw error; queued = true; }
    }
    if (queued) queue(sets);
    const best = e1rm(weight, reps);
    return { exercise: exercise.name, logged: count, weight, reps, ...(rir ? { rir: Number(rir) } : {}), ids: sets.map(s => s.id),
      pr: best > 0 && best > (previous?.e1rm ?? 0), e1rm: round1(best), previous_best_e1rm: previous?.e1rm ?? null, queued };
  }

  const { cache, offline, pushed } = await load();
  const meta = { ...(offline ? { offline } : {}), pending: pending().length };
  const sets = merged(cache);

  if (command === 'exercises') return { exercises: cache.backup.exercises.map(e => ({ name: e.name, muscle: e.muscle })), ...meta };
  if (command === 'today') {
    const date = named.date ?? day(Date.now());
    if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) throw new Fail('--date must be YYYY-MM-DD.');
    const list = sessions(sets.filter(s => day(s.time) === date));
    return { date, sessions: list, sets: list.reduce((t, s) => t + s.sets, 0), volume: round1(list.reduce((t, s) => t + s.volume, 0)), ...meta };
  }
  if (command === 'last') {
    const exercise = positional[0] ? resolve(cache, positional.join(' ')).name : null;
    const last = sets.filter(s => !exercise || s.exercise === exercise).at(-1);
    if (!last) return { session: null, ...meta };
    const [session] = sessions(sets.filter(s => s.session === last.session && (!exercise || s.exercise === exercise)));
    return { session, ...meta };
  }
  if (command === 'pr') {
    const exercise = positional[0] ? resolve(cache, positional.join(' ')).name : null;
    return { records: records(sets.filter(s => !exercise || s.exercise === exercise)), ...meta };
  }
  if (command === 'sync') {
    const onPhone = new Set(cache.backup.sets.map(s => s.id));
    return { pushed, snapshot_uploaded_at: cache.snapshotUploadedAt, agent_sets: cache.agentSets.length,
      not_on_phone_yet: cache.agentSets.filter(s => !onPhone.has(s.id)).length, ...meta };
  }
  throw new Fail(`Unknown command "${command}". Run help.`);
}

//
// Local MCP server over stdio: the same commands as tools, the guide as instructions.
//

const optional = (name: string, description: string) => ({ [name]: { type: 'string', description } });
const TOOLS = [
  { name: 'lazarus_guide', description: 'How to use Lazarus: data model, logging rules, parsing speech and photos. Read before first use.', inputSchema: { type: 'object', properties: {} } },
  { name: 'lazarus_exercises', description: 'Exact exercise names from the phone. Map what the user says to one of these.', inputSchema: { type: 'object', properties: {} } },
  { name: 'lazarus_log', description: 'Log sets. Weight in kg, or "bw" for bodyweight. Do not retry a call that returned ok.', inputSchema: { type: 'object', required: ['exercise', 'weight', 'reps'], properties: {
    exercise: { type: 'string', description: 'Exercise name; partial names work when unambiguous' },
    weight: { type: 'string', description: 'kg like "82.5", or "bw"' },
    reps: { type: 'integer', minimum: 1, maximum: 1000 },
    sets: { type: 'integer', minimum: 1, maximum: 20, description: 'Identical sets to log, default 1' },
    rir: { type: 'integer', minimum: 0, maximum: 10, description: 'Reps in reserve (RIR = 10 - RPE)' },
  } } },
  { name: 'lazarus_today', description: 'Sessions, sets and volume for today or a date.', inputSchema: { type: 'object', properties: optional('date', 'YYYY-MM-DD, default today') } },
  { name: 'lazarus_last', description: 'The last session, or the last time an exercise was done.', inputSchema: { type: 'object', properties: optional('exercise', 'Exercise name') } },
  { name: 'lazarus_pr', description: 'Personal records: best estimated 1RM set, heaviest weight, most reps.', inputSchema: { type: 'object', properties: optional('exercise', 'Exercise name; omit for all') } },
  { name: 'lazarus_sync', description: 'Push queued sets and refresh the phone data.', inputSchema: { type: 'object', properties: {} } },
];

function argvFor(tool: string, a: Record<string, unknown>): string[] {
  const opt = (flag: string, v: unknown) => v === undefined || v === null || v === '' ? [] : [flag, String(v)];
  switch (tool) {
    case 'lazarus_guide': return ['guide'];
    case 'lazarus_exercises': return ['exercises'];
    case 'lazarus_log': return ['log', String(a.exercise ?? ''), String(a.weight ?? ''), String(a.reps ?? ''), ...opt('--sets', a.sets), ...opt('--rir', a.rir)];
    case 'lazarus_today': return ['today', ...opt('--date', a.date)];
    case 'lazarus_last': return ['last', ...(a.exercise ? [String(a.exercise)] : [])];
    case 'lazarus_pr': return ['pr', ...(a.exercise ? [String(a.exercise)] : [])];
    case 'lazarus_sync': return ['sync'];
  }
  throw new Fail(`Unknown tool "${tool}".`);
}

async function mcp() {
  const send = (message: object) => process.stdout.write(JSON.stringify({ jsonrpc: '2.0', ...message }) + '\n');
  const { createInterface } = await import('node:readline');
  for await (const line of createInterface({ input: process.stdin })) {
    if (!line.trim()) continue;
    let request: { id?: number | string; method?: string; params?: Record<string, any> };
    try { request = JSON.parse(line); } catch { send({ id: null, error: { code: -32700, message: 'Parse error' } }); continue; }
    const { id, method, params = {} } = request;
    if (id === undefined) continue; // Notifications need no answer.
    const result = (value: object) => send({ id, result: value });
    if (method === 'initialize') result({ protocolVersion: params.protocolVersion ?? '2025-06-18', capabilities: { tools: {}, resources: {} },
      serverInfo: { name: 'lazarus', version: '0.6.0' }, instructions: GUIDE });
    else if (method === 'ping') result({});
    else if (method === 'tools/list') result({ tools: TOOLS });
    else if (method === 'resources/list') result({ resources: [{ uri: 'lazarus://guide', name: 'Lazarus guide', mimeType: 'text/markdown' }] });
    else if (method === 'resources/read' && params.uri === 'lazarus://guide') result({ contents: [{ uri: 'lazarus://guide', mimeType: 'text/markdown', text: GUIDE }] });
    else if (method === 'tools/call') {
      try {
        const out = await run(argvFor(String(params.name), params.arguments ?? {}));
        result({ content: [{ type: 'text', text: typeof out.help === 'string' ? out.help : JSON.stringify({ ok: true, ...out }) }] });
      } catch (error) {
        result({ content: [{ type: 'text', text: JSON.stringify({ ok: false, error: (error as Error).message }) }], isError: true });
      }
    } else send({ id, error: { code: -32601, message: `Method not found: ${method}` } });
  }
}

if (process.argv[2] === 'mcp') await mcp();
else {
  try {
    const result = await run(process.argv.slice(2));
    if (typeof result.help === 'string') console.log(result.help);
    else console.log(JSON.stringify({ ok: true, ...result }));
  } catch (error) {
    console.log(JSON.stringify({ ok: false, error: (error as Error).message }));
    process.exit(1);
  }
}
