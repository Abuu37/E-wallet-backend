-- Same wording as the other self-service descriptions.
UPDATE permissions SET description = 'Add money from their own linked bank' WHERE name = 'BANK_TOPUP';
UPDATE permissions SET description = 'Withdraw cash at an agent with their own PIN' WHERE name = 'WITHDRAW_REQUEST';
