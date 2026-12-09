-- payment-service: viewing and paying orders. ADMIN has all the permissions; a USER pays their orders.
INSERT INTO permissions (name, description, created_at, updated_at) VALUES
    ('payment:read',  'View payments',  now(), now()),
    ('payment:write', 'Pay orders',     now(), now());

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.name IN ('payment:read', 'payment:write')
WHERE r.name IN ('ADMIN', 'USER');
