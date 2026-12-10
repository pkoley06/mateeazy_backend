-- Room Finder Mode is now ON for new accounts (admins can switch it per user).
-- Only the column default changes; existing users keep whatever they have now.
ALTER TABLE app_users
    ALTER COLUMN is_looking_for_room SET DEFAULT TRUE;
