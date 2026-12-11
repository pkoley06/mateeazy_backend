-- Who the seeker would live with: LIVES_HERE, MOVING_OUT or OWNER.
-- NULL on rooms listed before the question existed; treated as LIVES_HERE.
ALTER TABLE listings
    ADD COLUMN IF NOT EXISTS host_residency VARCHAR(20);
