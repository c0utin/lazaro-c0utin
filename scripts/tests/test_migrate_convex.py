import copy
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
import zipfile

spec = importlib.util.spec_from_file_location("migrate_convex", Path(__file__).parents[1] / "migrate_convex.py")
migration = importlib.util.module_from_spec(spec)
spec.loader.exec_module(migration)


def fixture():
    return {
        "exercises": [{"_id": "e", "_creationTime": 1.25, "ownerId": "owner-a", "name": "Bench press", "createdAt": 1.0, "updatedAt": 2.0,
                       "muscleGroups": [{"muscleGroup": "chest", "priority": "primary", "volumeMultiplier": 1.0},
                                        {"muscleGroup": "triceps", "priority": "secondary", "volumeMultiplier": 0.5}]}],
        "sessions": [{"_id": "w", "_creationTime": 1.5, "ownerId": "owner-a", "startedAt": 1.0, "completedAt": 10.0, "notes": "Keep this note"}],
        "sessionExercises": [{"_id": "we", "ownerId": "owner-a", "_creationTime": 2.25, "createdAt": 2.0, "sessionId": "w", "exerciseId": "e", "order": 0.0}],
        "sessionSets": [{"_id": "s", "ownerId": "owner-a", "_creationTime": 3.25, "createdAt": 3.0, "sessionId": "w", "exerciseId": "e", "order": 0.0,
                         "kg": 62.5, "reps": 10.0, "rir": 2.0, "isWarmup": False, "clientId": "old-client"}],
    }


class MigrationTest(unittest.TestCase):
    def test_mapping_preserves_every_source_document_and_relationship(self):
        data = fixture()
        backup, report = migration.convert(data, created_at=1000)
        self.assertEqual(2, backup["version"])
        for table, target in migration.TABLES.items():
            self.assertEqual(data[table][0], json.loads(backup[target][0]["convexSourceJson"]))
            self.assertEqual(data[table][0]["_id"], backup[target][0]["id"])
        self.assertEqual("we", backup["sets"][0]["entryId"])
        self.assertEqual("62.5", backup["sets"][0]["weight"])
        self.assertEqual("10", backup["sets"][0]["reps"])
        self.assertEqual("2", backup["sets"][0]["rir"])
        self.assertEqual("Keep this note", backup["workouts"][0]["notes"])
        self.assertTrue(backup["sets"][0]["completed"])
        self.assertEqual(1, report["legacy_missing_completed_treated_as_true"])
        self.assertEqual("625.0", report["statistics"]["working_volume_kg"])
        self.assertEqual({"chest": "1.0", "triceps": "0.5"}, report["statistics"]["muscle_volume"])
        migration.verify_restored(backup, copy.deepcopy(backup))

    def test_explicit_unchecked_zero_rep_set_is_a_draft(self):
        data = fixture()
        data["sessionSets"][0].update(completed=False, reps=0.0, rir=None)
        backup, _ = migration.convert(data)
        self.assertFalse(backup["sets"][0]["completed"])
        self.assertEqual("", backup["sets"][0]["rir"])
        self.assertEqual("0", backup["sets"][0]["reps"])

    def test_rejects_fractional_reps_nonfinite_weight_and_invalid_completion(self):
        for field, value in [("reps", 1.5), ("kg", float("nan")), ("completed", None), ("reps", 0)]:
            with self.subTest(field=field, value=value):
                data = fixture()
                data["sessionSets"][0][field] = value
                with self.assertRaises(ValueError): migration.convert(data)

    def test_rejects_duplicates_and_missing_relations(self):
        for table in migration.TABLES:
            data = fixture()
            data[table].append(copy.deepcopy(data[table][0]))
            with self.assertRaises(ValueError): migration.convert(data)
        data = fixture()
        data["sessionExercises"].clear()
        with self.assertRaises(ValueError): migration.convert(data)

    def test_owner_selection_never_combines_accounts_implicitly(self):
        data = fixture()
        other = copy.deepcopy(data["exercises"][0])
        other.update(_id="other", ownerId="owner-b")
        data["exercises"].append(other)
        with self.assertRaises(ValueError): migration.select_owner(data)
        selected = migration.select_owner(data, "owner-a")
        self.assertEqual(1, len(selected["exercises"]))
        migration.convert(selected)
        with self.assertRaises(ValueError): migration.select_owner(data, "missing")

    def test_rejects_multiple_active_workouts(self):
        data = fixture()
        data["sessions"][0].pop("completedAt")
        data["sessions"].append({**data["sessions"][0], "_id": "w2"})
        with self.assertRaises(ValueError): migration.convert(data)

    def test_refuses_to_drop_picture_references(self):
        data = fixture()
        data["exercises"][0]["pictureStorageId"] = "image"
        with self.assertRaises(ValueError): migration.convert(data)

    def test_unknown_fields_are_retained_and_reported(self):
        data = fixture()
        data["sessions"][0]["customField"] = {"some": "data"}
        backup, report = migration.convert(data)
        self.assertTrue(any("customField" in w for w in report["warnings"]))
        self.assertEqual({"some": "data"}, json.loads(backup["workouts"][0]["convexSourceJson"])["customField"])

    def test_verification_detects_loss_or_edits(self):
        backup, _ = migration.convert(fixture())
        for key in ["weight", "convexSourceJson"]:
            changed = copy.deepcopy(backup)
            changed["sets"][0][key] = "changed"
            with self.assertRaises(ValueError): migration.verify_restored(backup, changed)

    def test_zip_reader_and_duplicate_json_field_rejection(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "fixture.zip"
            with zipfile.ZipFile(path, "w") as archive:
                for table, rows in fixture().items():
                    archive.writestr(f"{table}/documents.jsonl", "\n".join(json.dumps(r) for r in rows))
                archive.writestr("_storage/documents.jsonl", "")
            self.assertEqual(fixture(), migration.read_snapshot(path))
            with zipfile.ZipFile(path, "a") as archive:
                archive.writestr("../unsafe", "unused")
            with self.assertRaises(ValueError): migration.read_snapshot(path)
        with self.assertRaises(ValueError): migration.parse_json('{"id":1,"id":2}')

    def test_writer_is_private_and_never_overwrites(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "backup.json"
            migration.write_private(path, {"value": 1})
            self.assertEqual(0o600, path.stat().st_mode & 0o777)
            with self.assertRaises(FileExistsError): migration.write_private(path, {"value": 2})
            self.assertEqual({"value": 1}, json.loads(path.read_text()))


if __name__ == "__main__":
    unittest.main()
