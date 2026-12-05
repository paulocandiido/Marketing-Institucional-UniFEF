CREATE TABLE user_second_factors (
    user_id UUID PRIMARY KEY REFERENCES app_users(id),
    secret_ciphertext BYTEA NOT NULL,
    last_counter BIGINT NOT NULL,
    recovery_hashes TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
