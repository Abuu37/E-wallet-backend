-- V77: the company wallets get proper 12-digit account numbers like every other wallet, so tables show a number
-- instead of a label. Customers use 03, agent float 01, agent commission 02; company wallets use 09.
UPDATE wallets SET account_number = '090000000001' WHERE wallet_type = 'ESCROW_BANK';
UPDATE wallets SET account_number = '090000000002' WHERE wallet_type = 'REVENUE';
UPDATE wallets SET account_number = '090000000003' WHERE wallet_type = 'COMPANY_FUNDING';
UPDATE wallets SET account_number = '090000000004' WHERE wallet_type = 'COMMISSION';
UPDATE wallets SET account_number = '090000000005' WHERE wallet_type = 'PAYMENT_GATEWAY_CLEARING';
UPDATE wallets SET account_number = '090000000006' WHERE wallet_type = 'COMPANY_MASTER_ACCOUNT';
