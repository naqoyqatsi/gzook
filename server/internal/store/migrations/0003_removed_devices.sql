-- The keys of deleted devices, so that the server can tell them that they were
-- removed. Nothing here says which family they belonged to.
CREATE TABLE removed_devices (
  device_id   TEXT PRIMARY KEY,
  public_key  BLOB NOT NULL,
  removed_at  INTEGER NOT NULL
) STRICT;

CREATE INDEX removed_devices_by_time ON removed_devices (removed_at);

-- Also runs when a device is deleted together with its member or family.
CREATE TRIGGER remember_removed_device AFTER DELETE ON devices BEGIN
  INSERT INTO removed_devices (device_id, public_key, removed_at)
  VALUES (OLD.id, OLD.public_key, unixepoch());
END;
