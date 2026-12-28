-- Admin-controlled kill switches for the seasonal Winter & New Year theme and
-- Snow Catch mini-game so ops can turn either off instantly without an app update.
ALTER TABLE app_branding
    ADD COLUMN IF NOT EXISTS winter_theme_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS winter_game_enabled  BOOLEAN NOT NULL DEFAULT TRUE;
