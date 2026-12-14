-- The Team's automatic welcome. welcome_due_at is set only when someone finishes onboarding
-- from now on, so existing users are never sent one.
ALTER TABLE app_users
    ADD COLUMN welcome_due_at TIMESTAMPTZ,
    ADD COLUMN welcome_role VARCHAR(10);

CREATE INDEX idx_app_users_welcome_due ON app_users (welcome_due_at) WHERE welcome_due_at IS NOT NULL;

-- Admin-edited wording. A role without a row uses the built-in default.
CREATE TABLE welcome_templates (
    role VARCHAR(10) PRIMARY KEY,
    content TEXT NOT NULL,
    button_label VARCHAR(40),
    action_route VARCHAR(300),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
