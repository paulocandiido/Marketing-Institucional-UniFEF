-- Registry only: no Instagram credentials, OAuth grants, or connected accounts.
CREATE TABLE instagram_accounts (
    id UUID PRIMARY KEY,
    account_type VARCHAR(30) NOT NULL,
    course_id UUID REFERENCES courses (id),
    username VARCHAR(100) NOT NULL,
    display_name VARCHAR(150) NOT NULL,
    active BOOLEAN NOT NULL,
    registered_by UUID NOT NULL REFERENCES app_users (id),
    created_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL,
    CONSTRAINT instagram_accounts_username_unique UNIQUE (username),
    CONSTRAINT instagram_accounts_username_valid CHECK (username ~ '^[a-z0-9._]{1,100}$'),
    CONSTRAINT instagram_accounts_display_name_not_blank CHECK (BTRIM(display_name) <> ''),
    CONSTRAINT instagram_accounts_type_course_valid CHECK (
        (account_type = 'COURSE' AND course_id IS NOT NULL)
        OR (account_type = 'INSTITUTIONAL' AND course_id IS NULL)
    ),
    CONSTRAINT instagram_accounts_version_nonnegative CHECK (version >= 0)
);

CREATE INDEX instagram_accounts_course_idx ON instagram_accounts (course_id);
CREATE INDEX instagram_accounts_registered_by_idx ON instagram_accounts (registered_by);
CREATE UNIQUE INDEX instagram_accounts_single_institutional_idx
    ON instagram_accounts (account_type) WHERE account_type = 'INSTITUTIONAL';
