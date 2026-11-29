-- V78: references written by the first version of the company-move rows carried the time zone offset
-- (for example PLR-20261129+0300-E7725F28). Drop the offset so they match every other reference.
UPDATE transactions
SET reference_no = regexp_replace(reference_no, '^(FTU|CPI|PLR|SWP|BCH)-([0-9]{8})\+[0-9]{4}-', '\1-\2-')
WHERE reference_no ~ '^(FTU|CPI|PLR|SWP|BCH)-[0-9]{8}\+[0-9]{4}-';
