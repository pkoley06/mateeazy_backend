-- V50: Room details view count on listings (incremented when room details are opened).
ALTER TABLE listings
    ADD COLUMN IF NOT EXISTS views_count INTEGER NOT NULL DEFAULT 0;
