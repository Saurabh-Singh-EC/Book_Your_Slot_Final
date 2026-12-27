-- A user's role was a link table (user_role) to a role table holding comma-separated permissions. The role is now a
-- column of the user, and what each role may do is defined in code (the Role enum). Every user keeps their role.
ALTER TABLE user_info ADD COLUMN role VARCHAR(20) NULL;

UPDATE user_info u
    JOIN user_role ur ON ur.fk_user_id = u.id
    JOIN role r ON r.id = ur.fk_role_id
SET u.role = r.name;

-- Every account got a role at registration; any without one is a USER, the default.
UPDATE user_info SET role = 'USER' WHERE role IS NULL;

ALTER TABLE user_info MODIFY role VARCHAR(20) NOT NULL;

DROP TABLE user_role;
DROP TABLE role;
