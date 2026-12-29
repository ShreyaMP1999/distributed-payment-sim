ALTER TABLE ledger_entries
  ADD CONSTRAINT valid_direction CHECK (direction IN ('DEBIT', 'CREDIT')),
  ADD CONSTRAINT unique_payment_direction UNIQUE (payment_id, direction),
  ADD CONSTRAINT unique_payment_account UNIQUE (payment_id, account_id);

-- The new unique indexes also support lookups by payment_id.
DROP INDEX idx_ledger_payment;
