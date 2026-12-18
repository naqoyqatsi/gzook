# gzook server: database schema

Follows the decisions in `requirements.md`. The SQL below is the whole schema; the
server creates it with the files in `../server/internal/store/migrations`.

The server uses one SQLite database. Family data is stored in plain text in
ordinary tables, and the server can read it.

Conventions: IDs are random 128-bit values in text form. Times are Unix seconds
in UTC, unless stated otherwise. Foreign keys are on
(`PRAGMA foreign_keys = ON`) and the journal is in WAL mode.

## 1. Schema

```sql
-- Tenancy and identity ---------------------------------------------------

CREATE TABLE families (
  id              TEXT PRIMARY KEY,
  name            TEXT NOT NULL,
  status          TEXT NOT NULL DEFAULT 'active'
                  CHECK (status IN ('active', 'suspended')),
  created_at      INTEGER NOT NULL
) STRICT;

CREATE TABLE members (
  id          TEXT PRIMARY KEY,
  family_id   TEXT NOT NULL REFERENCES families ON DELETE CASCADE,
  name        TEXT NOT NULL,
  role        TEXT NOT NULL CHECK (role IN ('admin', 'parent', 'child')),
  recovery_code_hash  BLOB UNIQUE,    -- admins only
  created_at  INTEGER NOT NULL,
  UNIQUE (family_id, id)
) STRICT;

-- A device has the rights of the member it belongs to. The schedule, app_modes
-- and override columns are used only for child devices.
CREATE TABLE devices (
  id              TEXT PRIMARY KEY,
  family_id       TEXT NOT NULL,
  member_id       TEXT NOT NULL,
  name            TEXT NOT NULL,      -- "Sam's tablet"
  public_key      BLOB NOT NULL UNIQUE,
  schedule        TEXT NOT NULL DEFAULT '[]' CHECK (json_valid(schedule)),
                                      -- JSON list of locked windows
  app_modes       TEXT NOT NULL DEFAULT '{}' CHECK (json_valid(app_modes)),
                                      -- JSON object: package -> mode
  default_apps    TEXT NOT NULL DEFAULT '{}' CHECK (json_valid(default_apps)),
                                      -- JSON object: job -> package
  override_mode   TEXT CHECK (override_mode IN ('locked', 'unlocked')),
                                      -- unlocked = bonus time, locked = break time
  override_until  INTEGER,
  rules_version   INTEGER NOT NULL DEFAULT 1,
                                      -- +1 on each change to the rules above
  last_status     TEXT CHECK (json_valid(last_status)),
                                      -- JSON, latest report from a child device
  created_at      INTEGER NOT NULL,
  last_seen_at    INTEGER,
  revoked_at      INTEGER,            -- set = the key is rejected
  UNIQUE (family_id, id),
  CHECK ((override_mode IS NULL) = (override_until IS NULL)),
  FOREIGN KEY (family_id, member_id)
    REFERENCES members (family_id, id) ON DELETE CASCADE
) STRICT;

CREATE INDEX devices_by_member ON devices (family_id, member_id);

-- A device signs a challenge and gets a short-lived token.
CREATE TABLE sessions (
  token_hash  BLOB PRIMARY KEY,
  device_id   TEXT NOT NULL REFERENCES devices ON DELETE CASCADE,
  expires_at  INTEGER NOT NULL
) STRICT;

CREATE INDEX sessions_by_device ON sessions (device_id);

-- Joining ----------------------------------------------------------------

-- Operator -> new family, when signup is closed.
CREATE TABLE invites (
  code_hash   BLOB PRIMARY KEY,
  created_at  INTEGER NOT NULL,
  expires_at  INTEGER NOT NULL,
  used_at     INTEGER
) STRICT;

-- Existing device -> new device. Carried in the QR code.
CREATE TABLE enrollment_tokens (
  token_hash            BLOB PRIMARY KEY,
  family_id             TEXT NOT NULL,
  member_id             TEXT NOT NULL,  -- who the new device will belong to
  created_by_device_id  TEXT NOT NULL,
  expires_at            INTEGER NOT NULL,
  used_at               INTEGER,
  FOREIGN KEY (family_id, member_id)
    REFERENCES members (family_id, id) ON DELETE CASCADE,
  FOREIGN KEY (family_id, created_by_device_id)
    REFERENCES devices (family_id, id) ON DELETE CASCADE
) STRICT;

-- Reported by a child device ---------------------------------------------

-- Replaced as a whole. Kept out of `devices` because the list is large and
-- `devices` is updated often.
CREATE TABLE installed_apps (
  device_id    TEXT PRIMARY KEY REFERENCES devices ON DELETE CASCADE,
  apps         TEXT NOT NULL CHECK (json_valid(apps)),
  reported_at  INTEGER NOT NULL
) STRICT;

CREATE TABLE app_usage (
  device_id           TEXT NOT NULL REFERENCES devices ON DELETE CASCADE,
  day                 TEXT NOT NULL,  -- 2026-12-10, the device's local date
  package             TEXT NOT NULL,
  foreground_seconds  INTEGER NOT NULL,
  PRIMARY KEY (device_id, day, package)
) STRICT;

-- Relayed notifications. AUTOINCREMENT never reuses an ID, so a parent device
-- can ask for everything after the last ID it has.
CREATE TABLE notifications (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  device_id  TEXT NOT NULL REFERENCES devices ON DELETE CASCADE,
  client_id  TEXT NOT NULL,           -- chosen by the child device
  package    TEXT NOT NULL,
  title      TEXT,
  text       TEXT,
  posted_at  INTEGER NOT NULL,
  UNIQUE (device_id, client_id)
) STRICT;

CREATE INDEX notifications_by_device ON notifications (device_id, id);
CREATE INDEX notifications_by_time ON notifications (posted_at);

-- Parent -> child actions -------------------------------------------------

CREATE TABLE commands (
  id                   TEXT PRIMARY KEY,
  family_id            TEXT NOT NULL,
  target_device_id     TEXT NOT NULL,
  issued_by_device_id  TEXT NOT NULL,
  type                 TEXT NOT NULL CHECK (type IN ('uninstall_app')),
  package              TEXT NOT NULL,
  status               TEXT NOT NULL DEFAULT 'pending'
                       CHECK (status IN ('pending', 'done', 'failed')),
  error                TEXT,
  created_at           INTEGER NOT NULL,
  finished_at          INTEGER,
  FOREIGN KEY (family_id, target_device_id)
    REFERENCES devices (family_id, id) ON DELETE CASCADE,
  FOREIGN KEY (family_id, issued_by_device_id)
    REFERENCES devices (family_id, id) ON DELETE CASCADE
) STRICT;

CREATE INDEX commands_by_target ON commands (target_device_id, status);

-- Child -> parent requests -----------------------------------------------

CREATE TABLE requests (
  id           TEXT PRIMARY KEY,       -- chosen by the child device
  family_id    TEXT NOT NULL,
  member_id    TEXT NOT NULL,          -- the child
  device_id    TEXT NOT NULL,          -- the device that asked
  kind         TEXT NOT NULL CHECK (kind IN ('time', 'app', 'other')),
  minutes      INTEGER,                -- time
  package      TEXT,                   -- app
  text         TEXT,                   -- other
  note         TEXT,
  status       TEXT NOT NULL DEFAULT 'open'
               CHECK (status IN ('open', 'approved', 'declined', 'cancelled')),
                                       -- an open request past expires_at has expired
  reply        TEXT,
  app_mode     TEXT,                   -- what an approved app request set
  until        INTEGER,                -- the bonus time an approved time request gave
  answered_by  TEXT,                   -- member ID of the parent
  created_at   INTEGER NOT NULL,
  expires_at   INTEGER NOT NULL,
  answered_at  INTEGER,
  FOREIGN KEY (family_id, member_id)
    REFERENCES members (family_id, id) ON DELETE CASCADE,
  FOREIGN KEY (family_id, device_id)
    REFERENCES devices (family_id, id) ON DELETE CASCADE
) STRICT;

CREATE INDEX requests_by_family ON requests (family_id, created_at);
CREATE INDEX requests_by_device ON requests (device_id, status);

-- Push -------------------------------------------------------------------

CREATE TABLE push_subscriptions (
  device_id              TEXT PRIMARY KEY REFERENCES devices ON DELETE CASCADE,
  endpoint               TEXT NOT NULL,
  p256dh                 BLOB NOT NULL,
  auth                   BLOB NOT NULL,
  relayed_notifications  INTEGER NOT NULL DEFAULT 0
                         CHECK (relayed_notifications IN (0, 1)),
  created_at             INTEGER NOT NULL
) STRICT;

-- Keys that the server makes for itself.
CREATE TABLE server_keys (
  name   TEXT PRIMARY KEY,
  value  BLOB NOT NULL
) STRICT;;

-- Data volume ------------------------------------------------------------

-- Tracked for the operator; nothing is limited by it.
CREATE TABLE usage_counters (
  family_id    TEXT NOT NULL REFERENCES families ON DELETE CASCADE,
  day          TEXT NOT NULL,         -- 2026-12-10, UTC
  bytes_in     INTEGER NOT NULL DEFAULT 0,  -- calls and WebSocket
  bytes_out    INTEGER NOT NULL DEFAULT 0,
  relay_bytes  INTEGER NOT NULL DEFAULT 0,  -- at the relay's audio ports
  PRIMARY KEY (family_id, day)
) STRICT;

-- Keys of deleted devices. A trigger on devices fills it.
CREATE TABLE removed_devices (
  device_id   TEXT PRIMARY KEY,
  public_key  BLOB NOT NULL,
  removed_at  INTEGER NOT NULL
) STRICT;

CREATE INDEX removed_devices_by_time ON removed_devices (removed_at);

CREATE TRIGGER remember_removed_device AFTER DELETE ON devices BEGIN
  INSERT INTO removed_devices (device_id, public_key, removed_at)
  VALUES (OLD.id, OLD.public_key, unixepoch());
END;

-- Tasks ------------------------------------------------------------------

CREATE TABLE tasks (
  id          TEXT PRIMARY KEY,         -- chosen by the parent's app
  family_id   TEXT NOT NULL,
  member_id   TEXT NOT NULL,            -- the child
  title       TEXT NOT NULL,
  weekdays    TEXT CHECK (json_valid(weekdays)),  -- [1, 3, 5], or NULL for one day
  day         TEXT,                     -- 2026-12-14, when weekdays is NULL
  start       TEXT,                     -- 16:00, the device's local time
  minutes     INTEGER CHECK (minutes BETWEEN 5 AND 240),
  created_by  TEXT NOT NULL,            -- member ID of the parent
  created_at  INTEGER NOT NULL,
  deleted_at  INTEGER,                  -- kept for the history of its days
  CHECK ((weekdays IS NULL) != (day IS NULL)),
  CHECK (minutes IS NULL OR start IS NOT NULL),
  FOREIGN KEY (family_id, member_id)
    REFERENCES members (family_id, id) ON DELETE CASCADE
) STRICT;

CREATE INDEX tasks_by_member ON tasks (family_id, member_id);

-- One row per task and day on which the child marked it as done.
CREATE TABLE task_days (
  task_id  TEXT NOT NULL REFERENCES tasks ON DELETE CASCADE,
  day      TEXT NOT NULL,               -- the device's local date
  done_at  INTEGER NOT NULL,
  PRIMARY KEY (task_id, day)
) STRICT;

-- Releases ---------------------------------------------------------------

-- The APK files are stored on disk.
CREATE TABLE releases (
  id            INTEGER PRIMARY KEY,
  app           TEXT NOT NULL CHECK (app IN ('child', 'launcher')),
  version_code  INTEGER NOT NULL,
  version_name  TEXT NOT NULL,
  channel       TEXT NOT NULL DEFAULT 'stable',
  rollout_pct   INTEGER NOT NULL DEFAULT 100 CHECK (rollout_pct BETWEEN 0 AND 100),
  file_path     TEXT NOT NULL,
  sha256        BLOB NOT NULL,
  size          INTEGER NOT NULL,
  published_at  INTEGER NOT NULL,
  yanked_at     INTEGER,
  UNIQUE (app, channel, version_code)
) STRICT;
```

Notes:

- Deleting a `families` row deletes everything the family owns.
- The two-column foreign keys make the database itself reject a device, command
  or enrollment token that mixes two families.

## 2. Rules for a child device

A device's rules are its `schedule`, its `app_modes`, its `default_apps` and its
override.

`schedule` is a JSON list of windows:

```json
[{ "weekdays": [1, 2, 3, 4, 5], "from": "21:00", "to": "07:00" }]
```

- The device is locked inside a window and unlocked outside all windows.
- Weekdays are ISO numbers: 1 = Monday, 7 = Sunday. They name the day on which
  a window starts.
- Times are the device's local time. If `to` isn't later than `from`, the window
  ends on the next day, so equal times mean 24 hours.
- The server checks the windows before saving them.

`app_modes` is a JSON object:

```json
{ "com.android.dialer": "allowed", "com.example.game": "blocked" }
```

- An app that isn't listed has the mode `follow`.
- It may name apps that aren't installed on the device. The mode applies if the
  app is installed later.

`default_apps` is a JSON object with the app a parent chose for each job:

```json
{ "messages": "com.google.android.apps.messaging" }
```

- The jobs are `phone`, `messages`, `camera`, `clock` and `contacts`. A job that
  isn't listed keeps the phone's own default.
- Copying rules doesn't copy `default_apps`, because each phone has its own apps.

How rules are changed and delivered:

- Every change includes the `rules_version` it was based on. If that is still
  the current version, the server saves the change and increases the version in
  one statement. Otherwise it rejects the change and returns the current rules.
- The schedule is saved as a whole; app modes are changed one app at a time.
- "Back to schedule" sets `override_mode` and `override_until` to NULL.
- Copying a schedule or app modes replaces those of the target devices in one
  transaction. The devices are independent afterwards.
- Copying includes the version of each target device. If one of them is out of
  date, nothing is copied.
- After a change, the server notifies the child device and all of the family's
  parent devices. The message includes the new version and who made the change.
- A child device compares `rules_version` when it reconnects and downloads all of
  its rules if the version is different.
- The device keeps a local copy and computes its mode itself, so the rules work
  offline.

Commands are delivered the same way. The child device runs each command ID only
once.

## 3. Reports from a child device

`devices.last_status`:

```json
{ "battery": 82, "charging": false, "network": "wifi", "app_version": "1.0.0", "time_zone": "Asia/Yerevan", "reported_at": 1796925600 }
```

`installed_apps.apps`:

```json
[{ "package": "com.example.game", "label": "Game", "version": "1.4", "system": false }]
```

Reports don't change `rules_version`.

## 4. Retention

A daily job deletes `notifications` older than 7 days, `commands` that finished
more than 7 days ago, `requests` made more than 7 days ago, and `app_usage` and
`task_days` older than 90 days. It deletes a deleted task once it has no
`task_days` left.

It also deletes `usage_counters` older than a year.

Removing a device deletes its rules, reports, commands, requests, sessions and
push subscription. The row in `devices` stays, so that the key stays rejected. SQLite
overwrites deleted data (`PRAGMA secure_delete`).

When a row in `devices` is deleted with its member or family, a trigger keeps the
device's ID and public key in `removed_devices` for a year. With them the server can
tell a phone that was off at the time that it was removed. The table doesn't say
which family the device belonged to.

Deleted data disappears from backups after 30 days.
