# Personal agent sync (Muse)

Your personal agent logs sets for you. Tell it "bench, 85 for 6, two sets" by voice or send it a photo of your notes. It runs `lazarus-agent log` on its own machine, and the sets appear on your phone as a finished **Muse** workout for that day. It can also answer "what did I do today?" and "what's my bench PR?" from your phone's data.

There is no new server. The agent writes to the Turso database that cloud backup already uses, and the phone pulls through the existing Worker. Logging on the phone stays fully offline and never depends on the agent.

## How it works

```text
 you (voice/photo) ─▶ agent ─▶ lazarus-agent log ─▶ Turso: agent_sets (append-only)
                                                          │
 phone ◀── imports into Room as "Muse" workouts ◀── Worker GET /v1/agent-sets
   │
   └── cloud backup snapshot ─▶ Turso: snapshots ─▶ lazarus-agent today / last / pr
```

- **Every logged set is like a commit.** The agent only inserts rows, each with its own ID. Nothing updates or deletes them, so a sync can't overwrite one.
- **Offline is safe on both sides.** If Turso is unreachable, the agent appends the set to `~/.lazarus-agent/pending.jsonl` and pushes it on its next online command. The phone pulls when it next has a connection.
- **Imports are idempotent.** The phone uses the agent's set ID as the Room set ID, so pulling the same set twice adds nothing. The phone advances its cursor only after Room commits.
- **The phone never reopens a workout.** Agent sets go into one finished workout per day, `muse-YYYY-MM-DD`, using the phone's timezone. Your active workout is untouched, and no PR banners fire for imported sets. If you have unsaved edits open on that day's Muse session, the import waits until you save or discard them.
- **The agent reads your phone's data from the latest cloud backup snapshot.** It sees a phone workout once the app has backed it up, which happens after you finish a workout and every 12 hours. Its own sets show up immediately.
- **Pulling needs the same opt-in as backup.** The phone imports only after you sign in and choose **Enable cloud backup**. Signing out, switching accounts, or restoring pauses it. After a restore the phone replays agent sets from the start, and sets it already has are skipped.

The phone pulls when the app comes to the foreground, before every backup, and on **Back up now**.

## Setup

You need cloud backup working first: follow [cloud setup](cloud-backup.md), enable it on the phone, and let one backup finish.

1. Add the agent table to the database (safe to rerun; it only creates what's missing), then redeploy the Worker:

   ```sh
   export TURSO_DATABASE_URL="$(turso db show lazarus-backups --url)"
   export TURSO_AUTH_TOKEN="$(turso db tokens create lazarus-backups)"
   (cd cloud && bun run migrate && bun run deploy)
   ```

2. On the agent's machine, with [Bun](https://bun.sh) installed:

   ```sh
   git clone https://github.com/c0utin/lazaro-c0utin && cd lazaro-c0utin
   bun build agent/lazarus-agent.ts --compile --outfile ~/.local/bin/lazarus-agent

   export LAZARUS_TURSO_URL="libsql://lazarus-backups-you.turso.io"
   export LAZARUS_TURSO_TOKEN="..."          # a Turso token for that database
   export TZ=America/Sao_Paulo                # your timezone, for "today"
   lazarus-agent sync
   ```

   `sync` should print `"ok":true` with the time of your phone's latest snapshot.

| Variable | Meaning |
| --- | --- |
| `LAZARUS_TURSO_URL` | The cloud backup Turso database. |
| `LAZARUS_TURSO_TOKEN` | A token for it. It stays on the agent's machine, never in the app. |
| `LAZARUS_OWNER` | Optional. Detected automatically when one account backs up to the database. |
| `LAZARUS_AGENT_HOME` | Optional queue and cache directory, default `~/.lazarus-agent`. |
| `TZ` | Your timezone, so "today" matches the phone's day. |

## Commands

Every command prints one line of JSON. Errors print `{"ok":false,"error":"..."}` and exit 1.

```sh
lazarus-agent exercises                       # exercise names from the phone
lazarus-agent log bench 85 6 --sets 2 --rir 1 # partial names work when only one exercise matches
lazarus-agent log "pull up" bw 10             # bw = bodyweight (0 kg, as in the app)
lazarus-agent today [--date 2026-12-19]
lazarus-agent last [bench]
lazarus-agent pr [bench]
lazarus-agent sync                            # push queued sets, refresh the snapshot
```

`log` answers with the resolved exercise, the set IDs, `"pr": true` when the set beats your best estimated 1RM, and `"queued": true` when it is waiting offline. Unknown or ambiguous names return the similar exercises so the agent can ask. New exercises are created in the app.

## Example

> **You (voice note):** "Bench, 85 for 6, two sets, one in the tank."

```console
$ lazarus-agent log bench 85 6 --sets 2 --rir 1
{"ok":true,"exercise":"Barbell bench press","logged":2,"weight":85,"reps":6,"rir":1,"ids":[...],"pr":true,"e1rm":102,"previous_best_e1rm":101.3,"queued":false}
```

> **Agent:** "Logged 2 × 85 kg × 6 on Barbell bench press. That's a PR, about 102 kg estimated 1RM."

Open the app and today's **Muse** session has both sets.

## Instructions for your agent

```text
You log my gym training with the lazarus-agent CLI on your machine. It prints JSON.
- Run `lazarus-agent exercises` for exact names; map what I say to one of them.
- Log: `lazarus-agent log "<exercise>" <kg|bw> <reps> [--sets N] [--rir N]`.
- Questions: `lazarus-agent today`, `lazarus-agent last [exercise]`, `lazarus-agent pr [exercise]`.
- If "ok" is false, read "error": it lists similar names. Ask me if it's still unclear.
- Tell me when "pr" is true. "queued": true means it's saved and will sync later.
- You can't edit or delete sets; tell me to fix mistakes in the app.
```

## Limits

- Weights are kg, as in the app. Sets are logged at the time you run the command.
- The agent can't edit or delete sets. Fix mistakes on the phone; the phone's edits are not sent back as agent rows.
- After a restore, agent sets you had deleted on the phone come back, because the phone replays the agent log from the start.
- Snapshots are not end-to-end encrypted, and neither is the agent log.
