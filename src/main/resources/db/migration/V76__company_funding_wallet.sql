-- V76: a separate wallet for the company's own money paid into escrow (Company pay-in), so Revenue holds fees only.
DROP INDEX uk_wallets_singleton_company_types;
CREATE UNIQUE INDEX uk_wallets_singleton_company_types
    ON wallets (wallet_type)
    WHERE wallet_type IN ('COMPANY_MASTER_ACCOUNT', 'REVENUE', 'ESCROW_BANK', 'COMMISSION', 'PAYMENT_GATEWAY_CLEARING', 'COMPANY_FUNDING');

INSERT INTO wallets (id, user_id, wallet_type, account_number, currency, balance, status, version, account_name, created_at, updated_at)
VALUES (gen_random_uuid(), '11111111-1111-1111-1111-111111111111', 'COMPANY_FUNDING',
        'COMPANY-FUNDING-ACCOUNT', 'TZS', 0, 'ACTIVE', 0, 'Company Funding', NOW(), NOW());

UPDATE wallets SET account_name = 'Fee Revenue' WHERE wallet_type = 'REVENUE';
