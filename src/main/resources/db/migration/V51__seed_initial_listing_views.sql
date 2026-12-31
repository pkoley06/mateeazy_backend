-- V51: Seed realistic initial view counts (35–85) for existing listings at 0 views.
UPDATE listings
SET views_count = 35 + floor(random() * 51)::integer
WHERE views_count = 0;
