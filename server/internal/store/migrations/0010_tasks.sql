-- What a child should do, as their parents planned it.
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
