-- Short clips on a community post, kept apart from image_urls so older app versions
-- (which treat every image_urls entry as a picture) never try to draw a video.
ALTER TABLE community_posts ADD COLUMN IF NOT EXISTS video_urls TEXT[] DEFAULT '{}';
