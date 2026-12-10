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

-- Push -------------------------------------------------------------------

CREATE TABLE push_subscriptions (
  device_id   TEXT PRIMARY KEY REFERENCES devices ON DELETE CASCADE,
  type        TEXT NOT NULL CHECK (type IN ('webpush', 'unifiedpush')),
  endpoint    TEXT NOT NULL,
  p256dh      BLOB,
  auth        BLOB,
  relayed_notifications  INTEGER NOT NULL DEFAULT 0
                         CHECK (relayed_notifications IN (0, 1)),
  created_at  INTEGER NOT NULL
) STRICT;

-- Data volume ------------------------------------------------------------

-- Tracked for the operator; nothing is limited by it.
CREATE TABLE usage_counters (
  family_id    TEXT NOT NULL REFERENCES families ON DELETE CASCADE,
  day          TEXT NOT NULL,         -- 2026-12-10, UTC
  bytes_in     INTEGER NOT NULL DEFAULT 0,  -- calls and WebSocket
  bytes_out    INTEGER NOT NULL DEFAULT 0,
  relay_bytes  INTEGER NOT NULL DEFAULT 0,  -- audio through TURN, in + out
  PRIMARY KEY (family_id, day)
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
