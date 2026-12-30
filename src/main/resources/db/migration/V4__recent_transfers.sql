CREATE INDEX idx_ledger_recent ON ledger_entries (account_id, created_at DESC, id DESC);
DROP INDEX idx_ledger_account;
