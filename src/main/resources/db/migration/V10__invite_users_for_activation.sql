ALTER TABLE app_users ADD COLUMN activation_pending BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE user_invitations (
    user_id UUID PRIMARY KEY REFERENCES app_users(id),
    token_hash CHAR(64) NOT NULL UNIQUE,
    issued_by UUID NOT NULL REFERENCES app_users(id),
    user_access_version BIGINT NOT NULL,
    issuer_access_version BIGINT NOT NULL,
    issued_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    CONSTRAINT user_invitation_dates CHECK (expires_at > issued_at)
);
