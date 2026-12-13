-- What a child asks the parents for from their phone.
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
