-- Admin legal hold: a held account is skipped by the nightly purge.
ALTER TABLE app_users
    ADD COLUMN deletion_hold BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN deletion_hold_reason VARCHAR(500),
    ADD COLUMN deletion_hold_at TIMESTAMPTZ;

-- One row per purged account. Deliberately holds no personal details: the privacy
-- policy promises profile data is permanently deleted after the grace period.
CREATE TABLE deleted_accounts (
    user_id               UUID PRIMARY KEY,
    primary_auth_provider VARCHAR(32),
    account_created_at    TIMESTAMPTZ,
    deletion_requested_at TIMESTAMPTZ,
    purged_at             TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_deleted_accounts_purged_at ON deleted_accounts (purged_at DESC);
