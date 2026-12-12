-- The "MateEazy Team" account: a real users row so it can sit in a conversation with every
-- user, flagged so it is never shown as a person (discovery, user lists, counts, block/report).
ALTER TABLE app_users ADD COLUMN IF NOT EXISTS is_team BOOLEAN NOT NULL DEFAULT FALSE;

INSERT INTO app_users (id, firebase_uid, primary_auth_provider, full_name, gender, date_of_birth,
                       is_active, onboarding_completed, is_team)
VALUES ('00000000-0000-4000-8000-00000000ea01', 'mateeazy-team', 'ADMIN_CREATED', 'MateEazy Team',
        'OTHERS', DATE '2020-01-01', FALSE, FALSE, TRUE)
ON CONFLICT (firebase_uid) DO NOTHING;

-- What a message said before the sender edited or deleted it, kept for the admin security log.
CREATE TABLE IF NOT EXISTS message_revisions (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    message_id    UUID NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
    kind          VARCHAR(10) NOT NULL,
    content       TEXT NOT NULL,
    attachment_urls TEXT[] NOT NULL DEFAULT '{}',
    changed_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_message_revisions_message ON message_revisions(message_id);
