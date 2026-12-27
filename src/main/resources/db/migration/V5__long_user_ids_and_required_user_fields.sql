-- User ids were INT while every other table uses BIGINT: widened, with the columns that point to them. The foreign
-- keys must be dropped while the referenced column changes type, then are added again.
ALTER TABLE booking DROP FOREIGN KEY fk_booking_user;
ALTER TABLE notification DROP FOREIGN KEY fk_notification_user;

-- Registration always required these fields; the table now does too.
ALTER TABLE user_info
    MODIFY id BIGINT NOT NULL AUTO_INCREMENT,
    MODIFY first_name VARCHAR(255) NOT NULL,
    MODIFY last_name VARCHAR(255) NOT NULL,
    MODIFY email VARCHAR(255) NOT NULL,
    MODIFY password VARCHAR(255) NOT NULL,
    MODIFY address VARCHAR(255) NOT NULL;

ALTER TABLE booking MODIFY fk_user_id BIGINT NOT NULL;
ALTER TABLE notification MODIFY fk_user_id BIGINT NOT NULL;

ALTER TABLE booking ADD CONSTRAINT fk_booking_user FOREIGN KEY (fk_user_id) REFERENCES user_info (id);
ALTER TABLE notification ADD CONSTRAINT fk_notification_user FOREIGN KEY (fk_user_id) REFERENCES user_info (id);
