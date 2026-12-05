CREATE TABLE management_recovery_keys (
    user_id UUID PRIMARY KEY REFERENCES app_users(id),
    token_hash CHAR(64) NOT NULL UNIQUE,
    user_access_version BIGINT NOT NULL,
    issued_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    CHECK (expires_at > issued_at)
);
CREATE TABLE notification_reads (
    user_id UUID NOT NULL REFERENCES app_users(id),
    event_key CHAR(32) NOT NULL,
    read_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY(user_id,event_key)
);
