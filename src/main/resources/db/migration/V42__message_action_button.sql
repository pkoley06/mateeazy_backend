-- A MateEazy Team message may carry one button: where it opens in the app, and what it says.
ALTER TABLE messages ADD COLUMN IF NOT EXISTS action_route VARCHAR(300);
ALTER TABLE messages ADD COLUMN IF NOT EXISTS action_label VARCHAR(40);
