-- The parent's Ohanyan app is the gzook app "ohanyanparent". SQLite can't
-- change a CHECK, so the table is copied into a new one with the same columns.
CREATE TABLE releases_new (
  id            INTEGER PRIMARY KEY,
  app           TEXT NOT NULL CHECK (app IN ('child', 'launcher', 'ohanyan', 'ohanyanparent')),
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
INSERT INTO releases_new SELECT * FROM releases;
DROP TABLE releases;
ALTER TABLE releases_new RENAME TO releases;
