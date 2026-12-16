-- Sign in with Apple is removed; its identities can no longer sign in, and the
-- provider names now are google, github and local.
DELETE FROM user_identities WHERE provider = 'apple';
