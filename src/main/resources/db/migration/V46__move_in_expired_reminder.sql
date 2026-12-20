-- When the host was told that this room's move-in date has passed. Cleared whenever the host
-- changes the date, so a new date that later lapses gets its own reminder.
ALTER TABLE listings ADD COLUMN IF NOT EXISTS move_in_expired_notified_at TIMESTAMPTZ;
