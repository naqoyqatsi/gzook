-- The parent app uses only Web Push.
DROP TABLE push_subscriptions;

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
) STRICT;
