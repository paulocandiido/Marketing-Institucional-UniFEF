-- Tokens are encrypted by the application; the key is never stored in PostgreSQL.
CREATE TABLE instagram_connections (
    account_id UUID PRIMARY KEY REFERENCES instagram_accounts(id) ON DELETE CASCADE,
    instagram_user_id VARCHAR(100) NOT NULL UNIQUE,
    username VARCHAR(100) NOT NULL,
    token_ciphertext BYTEA,
    token_issued_at TIMESTAMPTZ NOT NULL,
    token_expires_at TIMESTAMPTZ NOT NULL,
    granted_scopes VARCHAR(500) NOT NULL,
    connected_by UUID NOT NULL REFERENCES app_users(id),
    connected_at TIMESTAMPTZ NOT NULL,
    last_verified_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(30) NOT NULL CHECK (status IN ('CONNECTED', 'REAUTH_REQUIRED')),
    revision BIGINT NOT NULL CHECK (revision >= 0),
    CHECK (token_expires_at > token_issued_at),
    CHECK ((status = 'CONNECTED' AND token_ciphertext IS NOT NULL)
        OR (status = 'REAUTH_REQUIRED' AND token_ciphertext IS NULL)),
    CHECK (instagram_user_id ~ '^[0-9]{1,100}$'),
    CHECK (username ~ '^[a-z0-9._]{1,100}$')
);

-- Only SHA-256 hashes of state and session identifiers are persisted.
CREATE TABLE instagram_oauth_states (
    state_hash CHAR(64) PRIMARY KEY,
    session_hash CHAR(64) NOT NULL,
    user_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    access_version BIGINT NOT NULL,
    account_id UUID NOT NULL REFERENCES instagram_accounts(id) ON DELETE CASCADE,
    account_version BIGINT NOT NULL,
    username VARCHAR(100) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX instagram_oauth_states_expiry_idx ON instagram_oauth_states(expires_at);
CREATE INDEX instagram_oauth_states_account_idx ON instagram_oauth_states(account_id);
