-- Reset links were stored as full URLs, so a copy of the table gave working links. Only a SHA-256 hash of the
-- key is kept now. Links waiting to be used (valid 30 minutes) are dropped: those users request a new one.
DELETE FROM reset_password;

ALTER TABLE reset_password
    DROP COLUMN reset_url,
    CHANGE COLUMN date expires_at DATETIME(6) NOT NULL,
    MODIFY email VARCHAR(255) NOT NULL,
    ADD COLUMN key_hash VARCHAR(64) NOT NULL,
    ADD CONSTRAINT uk_reset_password_key_hash UNIQUE (key_hash);
