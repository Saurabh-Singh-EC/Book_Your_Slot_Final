-- When the account was deleted at the user's request. The row stays only so their past bookings keep an owner; the
-- personal data in it is overwritten at that moment.
ALTER TABLE user_info ADD COLUMN deleted_at DATETIME(6) NULL;
