-- Email verification. Only adds: accounts that existed before count as verified, as they could already log in.
ALTER TABLE user_info ADD COLUMN email_verified_at DATETIME(6) NULL;
UPDATE user_info SET email_verified_at = NOW(6);

-- A verification link waiting to be used. Only a SHA-256 hash of its key is stored, like reset links.
CREATE TABLE email_verification (
    id         BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    fk_user_id BIGINT      NOT NULL,
    key_hash   VARCHAR(64) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_email_verification_key_hash UNIQUE (key_hash),
    CONSTRAINT fk_email_verification_user FOREIGN KEY (fk_user_id) REFERENCES user_info (id)
);
