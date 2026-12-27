-- V48: Discover city-first PostGIS slugs, couple_friendly flag, and mutual post-conversation ratings.
--
-- Notes (adapted to MateEazy's real schema):
--   * All primary keys are UUID (migrated in V14).
--   * Tables are `listings` and `app_users` (not `rooms` / `users`).
--   * `listings.location` (geography(Point, 4326) NOT NULL) and GiST index `idx_listings_location`
--     already exist since V2.
--   * `listings.gender_preference` is VARCHAR(20) with no CHECK constraint; COUPLE_ONLY is added
--     in the Java enum GenderPreference.

-- 1. Listing location slugs + district + couple_friendly flag
ALTER TABLE listings
    ADD COLUMN IF NOT EXISTS district        VARCHAR(100),
    ADD COLUMN IF NOT EXISTS city_slug       VARCHAR(120),
    ADD COLUMN IF NOT EXISTS metro_slug      VARCHAR(120),
    ADD COLUMN IF NOT EXISTS district_slug   VARCHAR(120),
    ADD COLUMN IF NOT EXISTS state_slug      VARCHAR(120),
    ADD COLUMN IF NOT EXISTS couple_friendly BOOLEAN NOT NULL DEFAULT FALSE;

-- Backfill normalized slugs from existing city / state_name values
UPDATE listings
SET city_slug = NULLIF(TRIM(BOTH '-' FROM REGEXP_REPLACE(LOWER(TRIM(COALESCE(city, ''))), '[^a-z0-9]+', '-', 'g')), ''),
    state_slug = NULLIF(TRIM(BOTH '-' FROM REGEXP_REPLACE(LOWER(TRIM(COALESCE(state_name, ''))), '[^a-z0-9]+', '-', 'g')), '')
WHERE city_slug IS NULL OR (state_slug IS NULL AND state_name IS NOT NULL);

-- Derive metro_slug (grouping well-known Indian metros) and district_slug fallback
UPDATE listings
SET metro_slug = CASE city_slug
        WHEN 'pune' THEN 'pune'
        WHEN 'pimpri-chinchwad' THEN 'pune'
        WHEN 'pcmc' THEN 'pune'
        WHEN 'hinjewadi' THEN 'pune'
        WHEN 'wakad' THEN 'pune'
        WHEN 'baner' THEN 'pune'
        WHEN 'bangalore' THEN 'bengaluru'
        WHEN 'bengaluru' THEN 'bengaluru'
        WHEN 'mumbai' THEN 'mumbai'
        WHEN 'navi-mumbai' THEN 'mumbai'
        WHEN 'thane' THEN 'mumbai'
        WHEN 'mira-bhayandar' THEN 'mumbai'
        WHEN 'delhi' THEN 'delhi-ncr'
        WHEN 'new-delhi' THEN 'delhi-ncr'
        WHEN 'gurugram' THEN 'delhi-ncr'
        WHEN 'gurgaon' THEN 'delhi-ncr'
        WHEN 'noida' THEN 'delhi-ncr'
        WHEN 'greater-noida' THEN 'delhi-ncr'
        WHEN 'ghaziabad' THEN 'delhi-ncr'
        WHEN 'faridabad' THEN 'delhi-ncr'
        WHEN 'kolkata' THEN 'kolkata'
        WHEN 'howrah' THEN 'kolkata'
        WHEN 'salt-lake' THEN 'kolkata'
        WHEN 'bidhannagar' THEN 'kolkata'
        WHEN 'new-town' THEN 'kolkata'
        WHEN 'hyderabad' THEN 'hyderabad'
        WHEN 'secunderabad' THEN 'hyderabad'
        WHEN 'chennai' THEN 'chennai'
        ELSE city_slug
    END,
    district_slug = COALESCE(district_slug, city_slug)
WHERE metro_slug IS NULL OR district_slug IS NULL;

-- Backfill couple_friendly for any existing row mentioning it in amenities or COUPLE_ONLY
UPDATE listings
SET couple_friendly = TRUE
WHERE couple_friendly = FALSE
  AND (
      gender_preference = 'COUPLE_ONLY'
      OR EXISTS (
          SELECT 1 FROM unnest(COALESCE(amenities, '{}'::text[])) a
          WHERE LOWER(TRIM(a)) IN ('couple friendly', 'couple_friendly', 'couple-friendly')
      )
  );

CREATE INDEX IF NOT EXISTS idx_listings_active_location_slugs
    ON listings (city_slug, metro_slug, district_slug)
    WHERE is_available = TRUE;

CREATE INDEX IF NOT EXISTS idx_listings_couple_friendly
    ON listings (couple_friendly)
    WHERE is_available = TRUE;

-- 2. User rating aggregates on app_users
ALTER TABLE app_users
    ADD COLUMN IF NOT EXISTS rating_avg   NUMERIC(3,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS rating_count INTEGER      NOT NULL DEFAULT 0;

-- 3. Mutual post-conversation ratings
CREATE TABLE IF NOT EXISTS user_ratings (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    conversation_id UUID        NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    rater_id        UUID        NOT NULL REFERENCES app_users(id)     ON DELETE CASCADE,
    ratee_id        UUID        NOT NULL REFERENCES app_users(id)     ON DELETE CASCADE,
    listing_id      UUID                 REFERENCES listings(id)      ON DELETE SET NULL,
    score           SMALLINT    NOT NULL CHECK (score BETWEEN 1 AND 5),
    comment         TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (rater_id <> ratee_id),
    UNIQUE (conversation_id, rater_id, ratee_id)
);

CREATE INDEX IF NOT EXISTS idx_user_ratings_ratee      ON user_ratings (ratee_id);
CREATE INDEX IF NOT EXISTS idx_user_ratings_rater      ON user_ratings (rater_id);
CREATE INDEX IF NOT EXISTS idx_user_ratings_score      ON user_ratings (score);
CREATE INDEX IF NOT EXISTS idx_user_ratings_created_at ON user_ratings (created_at DESC);

CREATE TABLE IF NOT EXISTS conversation_rating_prompts (
    conversation_id UUID        NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    user_id         UUID        NOT NULL REFERENCES app_users(id)     ON DELETE CASCADE,
    dismissed_at    TIMESTAMPTZ,
    PRIMARY KEY (conversation_id, user_id)
);

-- Fast eligibility checks for non-deleted messages per sender in a conversation
CREATE INDEX IF NOT EXISTS idx_messages_conv_sender_valid
    ON messages (conversation_id, sender_id, sent_at)
    WHERE is_deleted = FALSE;
