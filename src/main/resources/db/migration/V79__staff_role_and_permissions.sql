-- Four roles: ADMIN (everything), STAFF (back office, what the admin ticks), AGENT and CUSTOMER (fixed).
-- Permissions are marked for the audience that uses them. Only STAFF permissions are ticked on the Roles screen;
-- the agent and customer self-service permissions stay as they are and are never edited there.

ALTER TABLE permissions ADD COLUMN audience VARCHAR(10) NOT NULL DEFAULT 'SELF';

-- ---- one module per back-office menu item
INSERT INTO modules (id, name, description) VALUES
    (gen_random_uuid(), 'DASHBOARD', 'The overview of the platform'),
    (gen_random_uuid(), 'CUSTOMERS', 'Customer records and locking'),
    (gen_random_uuid(), 'AGENTS', 'Agent records, onboarding and PIN resets'),
    (gen_random_uuid(), 'TRANSACTIONS', 'Every transaction on the platform'),
    (gen_random_uuid(), 'LEDGER', 'The general ledger and trial balance'),
    (gen_random_uuid(), 'TREASURY', 'Company wallets, float requests, operations and the commission pool'),
    (gen_random_uuid(), 'TARIFFS', 'Fee and commission bands'),
    (gen_random_uuid(), 'STAFF', 'Back-office staff accounts'),
    (gen_random_uuid(), 'ROLES', 'Viewing roles and their permissions'),
    (gen_random_uuid(), 'AUDIT_LOG', 'The audit log');

-- ---- existing permissions that move to the new modules (renamed where the old name was misleading)
UPDATE permissions SET module_reference = (SELECT id FROM modules WHERE name = 'DASHBOARD'), audience = 'STAFF', description = 'View the overview' WHERE name = 'DASHBOARD_VIEW';
UPDATE permissions SET module_reference = (SELECT id FROM modules WHERE name = 'TRANSACTIONS'), audience = 'STAFF', description = 'View every transaction' WHERE name = 'TRANSACTION_VIEW_ALL';
UPDATE permissions SET module_reference = (SELECT id FROM modules WHERE name = 'LEDGER'), audience = 'STAFF', description = 'View the ledger book' WHERE name = 'LEDGER_VIEW';
UPDATE permissions SET module_reference = (SELECT id FROM modules WHERE name = 'AUDIT_LOG'), audience = 'STAFF', description = 'View the audit log' WHERE name = 'AUDIT_VIEW';
UPDATE permissions SET module_reference = (SELECT id FROM modules WHERE name = 'ROLES'), audience = 'STAFF', description = 'View roles and permissions' WHERE name = 'ROLE_VIEW';
UPDATE permissions SET module_reference = (SELECT id FROM modules WHERE name = 'TREASURY'), audience = 'STAFF', description = 'Run treasury operations' WHERE name = 'TREASURY_OPERATE';
UPDATE permissions SET module_reference = (SELECT id FROM modules WHERE name = 'TREASURY'), audience = 'STAFF', description = 'Fund the commission pool' WHERE name = 'COMMISSION_MANAGE';
UPDATE permissions SET name = 'AGENT_PIN_RESET', module_reference = (SELECT id FROM modules WHERE name = 'AGENTS'), audience = 'STAFF', description = 'Reset an agent PIN' WHERE name = 'AGENT_MANAGE';
UPDATE permissions SET name = 'TREASURY_APPROVE', module_reference = (SELECT id FROM modules WHERE name = 'TREASURY'), audience = 'STAFF', description = 'Approve or reject treasury requests' WHERE name = 'FLOAT_MANAGE';
UPDATE permissions SET name = 'TREASURY_VIEW', module_reference = (SELECT id FROM modules WHERE name = 'TREASURY'), audience = 'STAFF', description = 'View treasury balances and requests' WHERE name = 'COMPANY_WALLET_VIEW';
UPDATE permissions SET name = 'TARIFF_VIEW', module_reference = (SELECT id FROM modules WHERE name = 'TARIFFS'), audience = 'STAFF', description = 'View tariff bands' WHERE name = 'CHARGE_VIEW';
UPDATE permissions SET name = 'TARIFF_MANAGE', module_reference = (SELECT id FROM modules WHERE name = 'TARIFFS'), audience = 'STAFF', description = 'Change tariff bands' WHERE name = 'CHARGE_MANAGE';

-- ---- new back-office permissions
INSERT INTO permissions (id, name, description, module_reference, audience, created_at, updated_at)
SELECT gen_random_uuid(), v.name, v.description, (SELECT id FROM modules WHERE name = v.module), 'STAFF', NOW(), NOW()
FROM (VALUES
    ('CUSTOMER_RECORDS_VIEW', 'View customer records', 'CUSTOMERS'),
    ('CUSTOMER_LOCK', 'Lock or unlock a customer', 'CUSTOMERS'),
    ('AGENT_RECORDS_VIEW', 'View agent records', 'AGENTS'),
    ('AGENT_ONBOARD', 'Onboard an agent', 'AGENTS'),
    ('AGENT_UPDATE', 'Edit an agent or change their status', 'AGENTS'),
    ('STAFF_VIEW', 'View staff members', 'STAFF'),
    ('STAFF_MANAGE', 'Add, edit or deactivate staff', 'STAFF')
) AS v(name, description, module);

-- ---- grants: the admin holds every back-office permission, STAFF starts with the read-only set
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.name = 'ADMIN' AND p.audience = 'STAFF'
ON CONFLICT DO NOTHING;

INSERT INTO roles (id, name, description, created_at, updated_at)
VALUES (gen_random_uuid(), 'STAFF', 'Back-office staff. What they may open is ticked by an admin.', NOW(), NOW());

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.name = 'STAFF' AND p.name IN ('DASHBOARD_VIEW', 'CUSTOMER_RECORDS_VIEW', 'AGENT_RECORDS_VIEW', 'TRANSACTION_VIEW_ALL', 'TREASURY_VIEW', 'TARIFF_VIEW');

-- ---- permissions that were replaced or that nothing uses
DELETE FROM role_permissions WHERE permission_id IN (SELECT id FROM permissions WHERE name IN (
    'USER_VIEW', 'USER_CREATE', 'USER_UPDATE', 'ROLE_ASSIGN', 'FLOAT_VIEW',
    'CHECK_BALANCE', 'FEES_MANAGE', 'RECONCILIATION_VIEW', 'RECONCILIATION_MANAGE', 'FINANCIAL_REPORT_VIEW', 'SYSTEM_CONFIG',
    'LOAN_VIEW', 'LOAN_APPLY', 'LOAN_APPROVE', 'LOAN_REPAY'));
DELETE FROM permissions WHERE name IN (
    'USER_VIEW', 'USER_CREATE', 'USER_UPDATE', 'ROLE_ASSIGN', 'FLOAT_VIEW',
    'CHECK_BALANCE', 'FEES_MANAGE', 'RECONCILIATION_VIEW', 'RECONCILIATION_MANAGE', 'FINANCIAL_REPORT_VIEW', 'SYSTEM_CONFIG',
    'LOAN_VIEW', 'LOAN_APPLY', 'LOAN_APPROVE', 'LOAN_REPAY');
DELETE FROM modules WHERE id NOT IN (SELECT module_reference FROM permissions);
