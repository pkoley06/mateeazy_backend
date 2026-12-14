-- Enabling an account from the admin console left a self-disabled one marked DISABLED.
UPDATE app_users
   SET account_status = 'ACTIVE', disabled_at = NULL
 WHERE account_status = 'DISABLED' AND is_active = TRUE;
