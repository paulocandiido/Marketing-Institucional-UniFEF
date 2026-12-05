-- Bind a reviewed destination to the exact profile username selected at that time.
-- V3 did not preserve this identity, so existing unfinished work is suspended and
-- must be reviewed/confirmed again after upgrading. Simulated successes, unknown
-- results and their receipts remain intact and must never be resent by migration.
ALTER TABLE publication_destinations ADD COLUMN account_username VARCHAR(100);

UPDATE publication_destinations destination
SET account_username = account.username
FROM instagram_accounts account
WHERE account.id = destination.account_id;

ALTER TABLE publication_destinations ALTER COLUMN account_username SET NOT NULL;

UPDATE publication_destinations
SET status = 'SUSPENDED',
    approval = CASE WHEN required_approver = 'NONE' THEN 'NOT_REQUIRED' ELSE 'PENDING' END,
    approved_revision = NULL,
    approved_by = NULL,
    approval_reason = NULL,
    approved_at = NULL,
    confirmed_revision = NULL,
    problem = 'Vinculo do perfil atualizado. Revise o destino e confirme novamente.'
WHERE current AND status NOT IN ('SIMULATED', 'UNKNOWN');

CREATE INDEX publication_destination_profile_history_idx
    ON publication_destinations(account_username, fingerprint)
    WHERE status IN ('SIMULATED', 'UNKNOWN');
