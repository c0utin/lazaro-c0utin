#!/usr/bin/env python3
"""Convert a local Convex snapshot to Lazarus backup v2. No network access."""
import argparse
from collections import Counter, defaultdict
from decimal import Decimal
import hashlib
import json
import math
import os
from pathlib import Path, PurePosixPath
import time
import zipfile

TABLES = {"exercises": "exercises", "sessions": "workouts", "sessionExercises": "entries", "sessionSets": "sets"}
MUSCLES = {
    "chest": "Chest", "front-delts": "Front delts", "side-delts": "Side delts",
    "triceps": "Triceps", "lats": "Lats", "traps": "Traps", "rear-delts": "Rear delts",
    "biceps": "Biceps", "forearms": "Forearms", "quads": "Quads", "hamstrings": "Hamstrings",
    "glutes": "Glutes", "adductors": "Adductors", "calves": "Calves", "abs": "Abs",
    "back": "Back", "shoulders": "Shoulders", "core": "Core", "full-body": "Full body",
}
MAX_BYTES = 20 * 1024 * 1024
MAX_TIMESTAMP = 253402300799999
KNOWN_FIELDS = {
    "exercises": {"name", "muscleGroups", "pictureStorageId", "createdAt", "updatedAt"},
    "sessions": {"title", "notes", "startedAt", "completedAt"},
    "sessionExercises": {"sessionId", "exerciseId", "order", "createdAt"},
    "sessionSets": {"sessionId", "exerciseId", "order", "kg", "reps", "rir", "isWarmup", "completed", "createdAt", "clientId"},
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def unique_object(pairs):
    result = {}
    for key, value in pairs:
        require(key not in result, f"Duplicate JSON field: {key}")
        result[key] = value
    return result


def parse_json(text):
    def invalid_constant(value):
        raise ValueError(f"Invalid JSON number: {value}")
    return json.loads(text, object_pairs_hook=unique_object, parse_constant=invalid_constant)


def read_snapshot(path):
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        require(len(names) == len(set(names)), "ZIP contains duplicate member names.")
        require(len(names) <= 10_000, "ZIP contains too many members.")
        require(sum(i.file_size for i in archive.infolist()) <= 64 * 1024 * 1024, "Snapshot exceeds the 64 MB inspection limit.")
        for name in names:
            require(not PurePosixPath(name).is_absolute() and ".." not in PurePosixPath(name).parts, "ZIP contains an unsafe path.")
        data = {}
        for table in TABLES:
            name = f"{table}/documents.jsonl"
            require(name in names, f"Missing {name}. Use a complete snapshot export.")
            data[table] = [parse_json(line) for line in archive.read(name).decode("utf-8").splitlines() if line.strip()]
            require(all(isinstance(row, dict) for row in data[table]), f"{table} contains a non-object document.")
        for name in names:
            if name.endswith("/documents.jsonl") and name.split("/")[0] not in {*TABLES, "_tables"}:
                require(not archive.read(name).strip(), f"Nonempty unsupported table {name}. Refusing to omit its data.")
        return data


def text(value, label, limit=100, blank=False):
    require(isinstance(value, str) and len(value) <= limit and (blank or value.strip()), f"Invalid {label}.")
    return value


def numeric(value, label, low, high, integer=False):
    require(type(value) in (int, float) and math.isfinite(value) and low <= value <= high, f"Invalid {label}.")
    if integer:
        require(int(value) == value, f"Fractional {label} cannot be imported as an integer.")
        return int(value)
    return value


def timestamp(row, key):
    value = row.get(key)
    return None if value is None else numeric(value, key, 1, MAX_TIMESTAMP, integer=True)


def decimal_text(value, label, low, high, integer=False):
    value = numeric(value, label, low, high, integer)
    result = str(value) if integer else format(Decimal(str(value)).normalize(), "f")
    require(len(result) <= 12, f"{label} exceeds the native input length limit.")
    return result


def boolean(value, label):
    require(type(value) is bool, f"Invalid {label}; expected a boolean.")
    return value


def original(row):
    encoded = json.dumps(row, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
    require(len(encoded) <= 32_768, "An original document exceeds the provenance limit.")
    return encoded


def select_owner(data, owner_id=None):
    owners = {row.get("ownerId") for rows in data.values() for row in rows}
    require(all(owner is None or isinstance(owner, str) for owner in owners), "Invalid owner ID.")
    if owner_id is None:
        require(len(owners) <= 1, "Snapshot contains multiple owners or mixed owned/unowned data. Specify --owner-id explicitly.")
        return data
    require(owner_id in owners, "The requested owner does not exist in this snapshot.")
    return {table: [r for r in rows if r.get("ownerId") == owner_id] for table, rows in data.items()}


def convert(data, created_at=None):
    warnings = []
    limits = {"exercises": 10_000, "sessions": 20_000, "sessionExercises": 100_000, "sessionSets": 200_000}
    for table, rows in data.items():
        require(len(rows) <= limits[table], f"Too many {table} records.")
        ids = [text(r.get("_id"), f"{table} ID", 128) for r in rows]
        require(len(ids) == len(set(ids)), f"Duplicate IDs in {table}.")
        extras = set().union(*(r.keys() for r in rows)) - KNOWN_FIELDS[table] - {"_id", "_creationTime", "ownerId"}
        if extras:
            warnings.append(f"{table}: uninterpreted fields retained in convexSourceJson: {', '.join(sorted(extras))}")
    backup = {"format": "lazarus-backup", "version": 2, "createdAt": created_at or int(time.time() * 1000)}
    backup.update({key: [] for key in TABLES.values()})
    for row in data["exercises"]:
        require(not row.get("pictureStorageId"), "Exercise pictures need an image migration before this snapshot can be imported.")
        groups = row.get("muscleGroups")
        require(isinstance(groups, list) and 1 <= len(groups) <= 32, "Exercise must have 1 to 32 muscle contributions.")
        seen = set()
        for group in groups:
            require(isinstance(group, dict) and set(group) == {"muscleGroup", "priority", "volumeMultiplier"}, "Unrecognized muscle contribution fields.")
            name, priority, weight = group["muscleGroup"], group["priority"], group["volumeMultiplier"]
            require(name in MUSCLES and name not in seen, "Unknown or duplicate muscle group.")
            seen.add(name)
            numeric(weight, "muscle multiplier", 0.5, 1)
            require((priority == "primary" and weight == 1) or (priority == "secondary" and weight == 0.5), "Invalid priority/multiplier combination.")
        primary = next((g for g in groups if g["priority"] == "primary"), groups[0])
        backup["exercises"].append({
            "id": row["_id"], "name": text(row.get("name"), "exercise name"),
            "muscle": MUSCLES[primary["muscleGroup"]], "muscleGroups": groups,
            "createdAt": timestamp(row, "createdAt"), "updatedAt": timestamp(row, "updatedAt"),
            "convexSourceJson": original(row),
        })
    for row in data["sessions"]:
        started = timestamp(row, "startedAt")
        completed = timestamp(row, "completedAt")
        require(started is not None and (completed is None or completed >= started), "Invalid workout date range.")
        notes = row.get("notes")
        if notes is not None:
            text(notes, "workout notes", 10_000, blank=True)
        backup["workouts"].append({
            "id": row["_id"], "title": text(row.get("title", "Workout"), "workout title", blank=True),
            "startedAt": started, "completedAt": completed, "restEndsAt": None,
            "notes": notes, "convexSourceJson": original(row),
        })
    require(sum(w["completedAt"] is None for w in backup["workouts"]) <= 1, "More than one unfinished workout. Resolve this explicitly before importing.")
    exercise_ids = {e["id"] for e in backup["exercises"]}
    workout_ids = {w["id"] for w in backup["workouts"]}
    entry_ids = {}
    # Convex index ties are ordered by document creation time, not ZIP member order.
    entries = sorted(data["sessionExercises"], key=lambda r: (r.get("_creationTime", 0), r["_id"]))
    for row in entries:
        pair = (row.get("sessionId"), row.get("exerciseId"))
        require(pair[0] in workout_ids and pair[1] in exercise_ids, "Workout exercise contains a missing reference, possibly across owners.")
        require(pair not in entry_ids, "Duplicate workout/exercise pair; cannot associate sets unambiguously.")
        entry_ids[pair] = row["_id"]
        backup["entries"].append({
            "id": row["_id"], "workoutId": pair[0], "exerciseId": pair[1],
            "position": numeric(row.get("order"), "exercise order", 0, 2_000_000_000, integer=True),
            "createdAt": timestamp(row, "createdAt"), "convexSourceJson": original(row),
        })
    ties = sum(count - 1 for count in Counter((e["workoutId"], e["position"]) for e in backup["entries"]).values() if count > 1)
    if ties:
        warnings.append(f"{ties} tied exercise positions preserved; native display breaks ties by creation date and ID.")
    legacy_completed = 0
    for row in data["sessionSets"]:
        pair = (row.get("sessionId"), row.get("exerciseId"))
        require(pair in entry_ids, "A set has no matching workout exercise. Refusing to invent an entry or discard the set.")
        if "completed" not in row:
            legacy_completed += 1
        reps = decimal_text(row.get("reps"), "reps", 0, 1000, integer=True)
        completed = boolean(row.get("completed", True), "set completion")
        require(not completed or int(reps) >= 1, "A completed set has zero reps; correct it before importing.")
        backup["sets"].append({
            "id": row["_id"], "entryId": entry_ids[pair],
            "position": numeric(row.get("order"), "set order", 0, 2_000_000_000, integer=True),
            "weight": decimal_text(row.get("kg"), "weight", 0, 2000), "reps": reps,
            "rir": "" if row.get("rir") is None else decimal_text(row["rir"], "RIR", 0, 10, integer=True),
            "warmup": boolean(row.get("isWarmup"), "warm-up flag"), "completed": completed,
            "createdAt": timestamp(row, "createdAt"), "convexSourceJson": original(row),
        })
    require(len(json.dumps(backup, ensure_ascii=False).encode()) <= MAX_BYTES, "Converted backup exceeds 20 MB.")
    report = {
        "source_counts": {table: len(rows) for table, rows in data.items()},
        "output_counts": {key: len(backup[key]) for key in TABLES.values()},
        "legacy_missing_completed_treated_as_true": legacy_completed,
        "source_records_preserved": sum(len(rows) for rows in data.values()),
        "warnings": warnings,
        "source_metadata_policy": "Original documents, including IDs, timestamps, ownership and client metadata, are retained verbatim in meaning in convexSourceJson. This is archival data, not live app state.",
        "statistics": statistics(backup),
    }
    return backup, report


def statistics(backup):
    entries = {e["id"]: e for e in backup["entries"]}
    exercises = {e["id"]: e for e in backup["exercises"]}
    volume = Decimal(0)
    muscles = defaultdict(Decimal)
    per_workout = {w["id"]: {"completed_sets": 0, "working_volume_kg": Decimal(0)} for w in backup["workouts"]}
    for row in backup["sets"]:
        if not row["completed"]:
            continue
        entry = entries[row["entryId"]]
        per_workout[entry["workoutId"]]["completed_sets"] += 1
        if row["warmup"]:
            continue
        value = Decimal(row["weight"].replace(",", ".")) * int(row["reps"])
        volume += value
        per_workout[entry["workoutId"]]["working_volume_kg"] += value
        for group in exercises[entry["exerciseId"]]["muscleGroups"]:
            muscles[group["muscleGroup"]] += Decimal(str(group["volumeMultiplier"]))
    return {
        "active_workouts": sum(w["completedAt"] is None for w in backup["workouts"]),
        "completed_sets": sum(s["completed"] for s in backup["sets"]),
        "warmup_sets": sum(s["warmup"] for s in backup["sets"]),
        "working_volume_kg": str(volume),
        "muscle_volume": {key: str(value) for key, value in sorted(muscles.items())},
        "per_workout": {key: {**value, "working_volume_kg": str(value["working_volume_kg"])} for key, value in per_workout.items()},
    }


def verify_restored(expected, restored):
    require(restored.get("format") == "lazarus-backup" and restored.get("version") == 2, "Expected a native v2 export for verification.")
    for key in TABLES.values():
        rows = restored.get(key)
        require(isinstance(rows, list) and len(rows) == len(expected[key]), f"Restored {key} count differs.")
        actual = {row["id"]: row for row in rows}
        require(len(actual) == len(rows), f"Duplicate restored {key} IDs.")
        for row in expected[key]:
            require(actual.get(row["id"]) == row, f"Restored {key} record differs: {row['id']}")
    require(statistics(expected) == statistics(restored), "Restored statistics differ.")


def write_private(path, value):
    payload = (json.dumps(value, ensure_ascii=False, indent=2, allow_nan=False) + "\n").encode()
    require(len(payload) <= MAX_BYTES, "Output exceeds 20 MB.")
    with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "wb") as output:
        output.write(payload)
        output.flush()
        os.fsync(output.fileno())
    return hashlib.sha256(payload).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("snapshot", type=Path)
    parser.add_argument("--output", type=Path, help="New native backup file. Existing files are never overwritten.")
    parser.add_argument("--report", type=Path)
    parser.add_argument("--owner-id", help="Required for a snapshot containing multiple accounts.")
    parser.add_argument("--verify-restored", type=Path, help="Compare an actual native re-export with the original snapshot; writes nothing.")
    args = parser.parse_args()
    try:
        snapshot = args.snapshot.expanduser()
        data = select_owner(read_snapshot(snapshot), args.owner_id)
        backup, report = convert(data)
        report["snapshot_sha256"] = hashlib.sha256(snapshot.read_bytes()).hexdigest()
        if args.verify_restored:
            require(args.verify_restored.stat().st_size <= MAX_BYTES, "Restored backup exceeds 20 MB.")
            restored = parse_json(args.verify_restored.read_text())
            verify_restored(backup, restored)
            print("Verified every record, original source document, and derived statistic against the snapshot.")
            return
        require(args.output is not None, "Specify --output or --verify-restored.")
        output = args.output.expanduser()
        report_path = (args.report or output.with_suffix(".report.json")).expanduser()
        require(output.resolve() != report_path.resolve(), "Backup and report must use different paths.")
        require(not output.exists() and not report_path.exists(), "An output file already exists; choose new paths.")
        report["backup_sha256"] = write_private(output, backup)
        write_private(report_path, report)
        print(json.dumps({"backup": str(output), "report": str(report_path), "counts": report["output_counts"], "warnings": report["warnings"]}, indent=2))
    except (ValueError, OSError, zipfile.BadZipFile, KeyError, TypeError) as error:
        parser.exit(1, f"Migration stopped: {error}\n")


if __name__ == "__main__":
    main()
