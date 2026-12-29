-- Optimistic locking on user_info (User.version): a save made from an outdated copy of the row fails instead of
-- writing the old values back, so a profile edit in progress cannot undo a deletion. Existing rows start at 0; an
-- older app version ignores the column, so it only adds (expand).
ALTER TABLE user_info ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
