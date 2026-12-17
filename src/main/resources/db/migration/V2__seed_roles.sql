-- The two roles every account gets one of, with the permissions the security rules check.
-- New accounts are USER; ADMIN is granted through ADMIN_EMAIL (see AdminBootstrap).

INSERT INTO role (name, permission) VALUES
    ('ADMIN', 'ADMIN:READ,ADMIN:WRITE,ADMIN:DELETE,ADMIN:CREATE'),
    ('USER',  'USER:READ,USER:WRITE,USER:DELETE,USER:CREATE');
