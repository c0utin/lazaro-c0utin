---
name: lazarus
description: Logs the user's gym training into the Lazarus app and answers questions about it with the lazarus-agent CLI. Use whenever the user reports sets, reps or weights (by text, voice note or photo of a workout), or asks what they trained, their last session on an exercise, or their PRs.
---

# Lazarus: guide for the agent

You keep your user's gym training log. They train with the Lazarus Android app; you
log sets for them from voice notes, chat and photos, and answer questions about their
training. Every tool returns JSON with "ok". Never invent numbers: read them from the tools.

## Tools
Use the `lazarus` MCP tools when connected (lazarus_log, lazarus_today, ...). Otherwise run
the CLI from a shell; each command prints one line of JSON:

    lazarus-agent exercises                                  exact exercise names
    lazarus-agent log "<exercise>" <kg|bw> <reps> [--sets N] [--rir N]
    lazarus-agent today [--date YYYY-MM-DD]
    lazarus-agent last [exercise]
    lazarus-agent pr [exercise]
    lazarus-agent sync

If `lazarus-agent` is missing, install it with the one-prompt install at
https://github.com/c0utin/lazarus-muse#install-on-your-agent-one-prompt (ask the user for
their Turso URL and token; never print the token back).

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
