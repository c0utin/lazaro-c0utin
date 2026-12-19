# Personal agent sync (Muse)

Your personal agent logs sets for you. Tell it "bench, 85 for 6, two sets" by voice or send it a photo of your notes. It runs `lazarus-agent log` on its own machine, and the sets show up on your phone as a finished **Muse** workout for that day. It also answers "what did I do today?" and "what's my bench PR?" from your phone's data.

Your own Turso database is the only thing online. There is no server, no web app, and nothing to deploy. The agent runs a headless command-line tool, the phone runs the app, and both talk to the database directly.

```text
 you (voice/photo) ─▶ agent ─▶ lazarus-agent log ─▶ Turso: agent_sets (append-only)
                                                          │
 phone (Room) ◀── imports as finished "Muse" workouts ◀───┘
   │
   └── uploads a snapshot ─▶ Turso: snapshots ─▶ lazarus-agent today / last / pr
```

## How it stays safe

- **Every logged set is like a commit.** The agent only inserts rows, each with its own ID. Nothing updates or deletes them, so a sync can't overwrite one.
- **Offline works on both sides.** The phone logs without a connection, as always. The agent queues sets in `~/.lazarus-agent/pending.jsonl` and pushes them on its next online command.
- **Imports are idempotent.** The phone uses the agent's set ID in Room, so importing a set twice adds nothing. It advances its position only after Room commits.
- **The phone never reopens a workout.** Agent sets go into one finished workout per day, named `muse-YYYY-MM-DD` and dated in the phone's timezone. Your active workout is untouched, and no PR banners fire. If you have unsaved edits open on that day's Muse session, the import waits until you save or discard them.
- **The agent sees your phone workouts after the phone syncs.** The phone syncs when the app opens, after you finish or edit a workout, and on **Sync now**. Each sync imports agent sets first, then uploads a snapshot if anything changed. It keeps the ten newest snapshots.
- **The token stays out of the APK.** You paste it into the app, which stores it encrypted with the Android Keystore. On the agent's machine it's an environment variable.
- **Restore replays the agent log.** After restoring a backup, the phone imports agent sets again, skipping ones it already has.

## Setup

1. Create the database and a token ([Turso CLI](https://docs.turso.tech/cli/introduction), or the Turso dashboard):

   ```sh
   turso db create lazarus
   turso db show lazarus --url        # the database URL
   turso db tokens create lazarus     # the token
   ```

2. **Phone:** open **Backup > Agent sync**, paste the URL and token, and tap **Connect**. The app creates the tables and uploads your first snapshot.

3. **Agent's machine:** paste the [one-prompt install](../README.md#install-on-your-agent-one-prompt) into your agent, or run it yourself. It needs only `curl` and `tar`; pick `linux-x64`, `linux-arm64`, `darwin-x64` or `darwin-arm64`:

   ```sh
   curl -fsSL https://github.com/c0utin/lazarus-muse/releases/latest/download/lazarus-agent-linux-x64.tar.gz | tar -xz -C /tmp
   LAZARUS_TURSO_URL="libsql://lazarus-you.turso.io" LAZARUS_TURSO_TOKEN="..." TZ=America/Sao_Paulo /tmp/lazarus-agent-linux-x64/install.sh
   ```

   From a git checkout with [Bun](https://bun.sh), `./agent/install.sh` builds the same executable instead. `./agent/package.sh` builds the four release tarballs into `dist/`.

   The installer puts only the headless `~/.local/bin/lazarus-agent` in place, saves the settings to `~/.lazarus-agent/env` (mode 600), and runs `sync`, which should print `"ok":true`.

4. **Give the agent the tools and the know-how.** `lazarus-agent mcp` is a local MCP server over stdio: no port and no network server. It exposes `lazarus_log`, `lazarus_today`, `lazarus_last`, `lazarus_pr`, `lazarus_exercises`, `lazarus_sync` and `lazarus_guide`. It also sends the guide as MCP instructions, so the agent knows how to parse "3x8 at 80", photos, pounds and RPE without extra prompting. Register it:

   ```json
   {"mcpServers": {"lazarus": {"command": "/home/you/.local/bin/lazarus-agent", "args": ["mcp"]}}}
   ```

   Claude Code: `claude mcp add lazarus -- ~/.local/bin/lazarus-agent mcp`. Agents without MCP can run `lazarus-agent guide` and use the commands below.

5. **Agents that use skills:** the installer also puts a standard skill at `~/.lazarus-agent/skills/lazarus/SKILL.md`. Copy that folder into the agent's skills directory (Claude Code: `~/.claude/skills/`, Amp: `~/.config/amp/skills/`), and the agent loads it whenever you talk about training. It holds the same guide the MCP server sends, plus the CLI commands. The source is [agent/skills/lazarus/SKILL.md](../agent/skills/lazarus/SKILL.md); edit it there, and `lazarus-agent guide` and the MCP instructions change with it.

| Variable | Meaning |
| --- | --- |
| `LAZARUS_TURSO_URL` | The database URL, the same one you entered in the app. |
| `LAZARUS_TURSO_TOKEN` | A token for it. |
| `LAZARUS_AGENT_HOME` | Optional queue, cache and settings directory, default `~/.lazarus-agent`. Settings in its `env` file are used when the variables are unset. |
| `TZ` | Your timezone, so "today" matches the phone. |

## Commands

Every command prints one line of JSON. Errors print `{"ok":false,"error":"..."}` and exit 1.

```sh
lazarus-agent exercises                       # exercise names from the phone
lazarus-agent log bench 85 6 --sets 2 --rir 1 # partial names work when only one exercise matches
lazarus-agent log "pull up" bw 10             # bw = bodyweight (0 kg, as in the app)
lazarus-agent today [--date 2026-12-19]
lazarus-agent last [bench]
lazarus-agent pr [bench]
lazarus-agent sync                            # push queued sets, refresh the phone's data
```

`log` answers with the resolved exercise, the set IDs, and `"pr": true` when the set beats your best estimated 1RM. It also returns `"queued": true` when the set is waiting offline. For an unknown or ambiguous name, it returns similar exercise names so the agent can ask you. Create new exercises in the app.

## Example

> **You (voice note):** "Bench, 85 for 6, two sets, one in the tank."

```console
$ lazarus-agent log bench 85 6 --sets 2 --rir 1
{"ok":true,"exercise":"Barbell bench press","logged":2,"weight":85,"reps":6,"rir":1,"ids":[...],"pr":true,"e1rm":102,"previous_best_e1rm":101.3,"queued":false}
```

> **Agent:** "Logged 2 × 85 kg × 6 on Barbell bench press. That's a PR, about 102 kg estimated 1RM."

Open the app, and today's **Muse** session has both sets.

## Instructions for your agent

With the MCP server, the agent gets the full guide automatically (`lazarus-agent guide` prints it). Without MCP, this short version works:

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

- Weights are kg, as in the app. Each set is timestamped when the command runs.
- The agent can't edit or delete sets. Fix mistakes on the phone.
- If you delete a Muse set on the phone and later restore a backup, the set comes back from the agent log.
- Anyone with the token can read and write the database. Training data in Turso is not end-to-end encrypted.
