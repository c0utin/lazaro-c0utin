PRAGMA foreign_keys = ON;
CREATE TABLE IF NOT EXISTS devices (
    owner TEXT NOT NULL,
    device_id TEXT NOT NULL,
    name TEXT NOT NULL,
    last_sequence INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (owner, device_id)
);
CREATE TABLE IF NOT EXISTS snapshots (
    owner TEXT NOT NULL,
    id TEXT NOT NULL,
    device_id TEXT NOT NULL,
    device_name TEXT NOT NULL,
    sequence INTEGER NOT NULL,
    uploaded_at INTEGER NOT NULL,
    backup_created_at INTEGER NOT NULL,
    format_version INTEGER NOT NULL,
    workout_count INTEGER NOT NULL,
    exercise_count INTEGER NOT NULL,
    set_count INTEGER NOT NULL,
    byte_count INTEGER NOT NULL,
    sha256 TEXT NOT NULL,
    backup_json TEXT NOT NULL,
    PRIMARY KEY (owner, id),
    UNIQUE (owner, device_id, sequence),
    FOREIGN KEY (owner, device_id) REFERENCES devices(owner, device_id)
);
CREATE INDEX IF NOT EXISTS snapshots_by_owner_upload ON snapshots(owner, uploaded_at DESC);
CREATE INDEX IF NOT EXISTS snapshots_by_device_sequence ON snapshots(owner, device_id, sequence DESC);
