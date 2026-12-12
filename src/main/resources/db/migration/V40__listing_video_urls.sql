-- Short walkthrough videos on a room, kept apart from photo_urls so older app versions
-- (which treat every photo_urls entry as an image) never try to draw a video.
ALTER TABLE listings ADD COLUMN IF NOT EXISTS video_urls TEXT[] DEFAULT '{}';
