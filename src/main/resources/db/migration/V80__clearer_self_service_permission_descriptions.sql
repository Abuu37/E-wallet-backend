-- The Roles screen now shows what agents and customers can do. These descriptions say it plainly.
UPDATE permissions SET description = 'Open their own agent dashboard, transactions and profile' WHERE name = 'AGENT_VIEW';
UPDATE permissions SET description = 'Request float from the company with a deposit slip' WHERE name = 'REQUEST_FLOAT';
UPDATE permissions SET description = 'Cash a customer in' WHERE name = 'TOPUP_CREATE';
UPDATE permissions SET description = 'See the cash-ins they made' WHERE name = 'TOPUP_VIEW';
UPDATE permissions SET description = 'Pay out cash to a customer' WHERE name = 'WITHDRAWAL_CREATE';
UPDATE permissions SET description = 'See their own transactions' WHERE name = 'TRANSACTION_VIEW_OWN';
UPDATE permissions SET description = 'Open the full detail and receipt of their own transaction' WHERE name = 'TRANSACTION_VIEW_DETAILS';
UPDATE permissions SET description = 'See their own wallet and balance' WHERE name = 'WALLET_VIEW';
UPDATE permissions SET description = 'See their own profile, identity check and linked banks' WHERE name = 'CUSTOMER_VIEW';
UPDATE permissions SET description = 'Update their own profile, identity check and linked banks' WHERE name = 'CUSTOMER_UPDATE';
UPDATE permissions SET description = 'Send money to another wallet with their own PIN' WHERE name = 'WALLET_TO_WALLET_TRANSFER';
UPDATE permissions SET description = 'Send money from the wallet to their own bank' WHERE name = 'WALLET_TO_BANK_TRANSFER';
