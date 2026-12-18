-- The app a parent chose for each job on the child device, such as
-- {"messages": "com.google.android.apps.messaging"}. Part of the device's rules.
ALTER TABLE devices ADD COLUMN default_apps TEXT NOT NULL DEFAULT '{}' CHECK (json_valid(default_apps));
