-- A task has a time by which it should be done, instead of a start and a
-- duration. The deadline of an existing task is the end of its time.
CREATE TEMP TABLE kept_task_days AS SELECT * FROM task_days;
DROP TABLE task_days;
CREATE TEMP TABLE kept_tasks AS SELECT * FROM tasks;
DROP TABLE tasks;

CREATE TABLE tasks (
  id          TEXT PRIMARY KEY,         -- chosen by the parent's app
  family_id   TEXT NOT NULL,
  member_id   TEXT NOT NULL,            -- the child
  title       TEXT NOT NULL,
  weekdays    TEXT CHECK (json_valid(weekdays)),  -- [1, 3, 5], or NULL for one day
  day         TEXT,                     -- 2026-12-14, when weekdays is NULL
  due         TEXT,                     -- 17:00, the device's local time
  created_by  TEXT NOT NULL,            -- member ID of the parent
  created_at  INTEGER NOT NULL,
  deleted_at  INTEGER,                  -- kept for the history of its days
  CHECK ((weekdays IS NULL) != (day IS NULL)),
  FOREIGN KEY (family_id, member_id)
    REFERENCES members (family_id, id) ON DELETE CASCADE
) STRICT;

CREATE INDEX tasks_by_member ON tasks (family_id, member_id);

INSERT INTO tasks (id, family_id, member_id, title, weekdays, day, due, created_by, created_at, deleted_at)
SELECT id, family_id, member_id, title, weekdays, day,
  CASE
    WHEN start IS NULL OR minutes IS NULL THEN start
    WHEN strftime('%H:%M', start, '+' || minutes || ' minutes') < start THEN '23:59'
    ELSE strftime('%H:%M', start, '+' || minutes || ' minutes')
  END,
  created_by, created_at, deleted_at
FROM kept_tasks;

-- One row per task and day on which the child marked it as done.
CREATE TABLE task_days (
  task_id  TEXT NOT NULL REFERENCES tasks ON DELETE CASCADE,
  day      TEXT NOT NULL,               -- the device's local date
  done_at  INTEGER NOT NULL,
  PRIMARY KEY (task_id, day)
) STRICT;

INSERT INTO task_days SELECT * FROM kept_task_days;
DROP TABLE kept_task_days;
DROP TABLE kept_tasks;
