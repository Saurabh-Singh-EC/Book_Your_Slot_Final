-- At most one verification link per user, enforced by the database: a resend replaces it in one conditional UPDATE.
-- Simultaneous resends before this could leave several links: only the newest one stays.
DELETE older FROM email_verification older
    JOIN email_verification newer ON newer.fk_user_id = older.fk_user_id AND newer.id > older.id;

-- The unique key also serves the foreign key, so the index MySQL created for the foreign key in V6 is dropped.
ALTER TABLE email_verification
    ADD CONSTRAINT uk_email_verification_user UNIQUE (fk_user_id),
    DROP INDEX fk_email_verification_user;
