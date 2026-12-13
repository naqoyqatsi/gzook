-- 1 = the child device lets the child turn on Android's developer options and
-- USB debugging. Part of the device's rules.
ALTER TABLE devices ADD COLUMN developer INTEGER NOT NULL DEFAULT 0 CHECK (developer IN (0, 1));
