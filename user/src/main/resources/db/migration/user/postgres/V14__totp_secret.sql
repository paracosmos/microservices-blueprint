-- The member's TOTP secret (RFC 6238) for two-step sign-in, sealed with
-- AES-256-GCM under APP__AUTH__MFA__ENCRYPTION_KEY: Base64 of nonce (12
-- bytes), ciphertext (20) and tag (16), 64 characters. NULL while TOTP is
-- off; a value means it is on. Same column as the Rust services
-- (migrations/user V9).
ALTER TABLE users ADD COLUMN totp_secret_enc VARCHAR(128);
