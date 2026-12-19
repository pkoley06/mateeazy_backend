-- Browser push for the website. Kept apart from fcm_token so signing in on the web
-- never replaces the phone's token (and the phone keeps getting its pushes).
ALTER TABLE app_users
    ADD COLUMN IF NOT EXISTS web_fcm_token VARCHAR(512);
