-- Explicitly preserve all older confirmations as simulations.
ALTER TABLE publication_destinations ADD COLUMN execution_mode VARCHAR(20) NOT NULL DEFAULT 'SIMULATION'
    CHECK (execution_mode IN ('SIMULATION','REAL'));
ALTER TABLE publication_destinations DROP CONSTRAINT publication_destinations_status_check;
ALTER TABLE publication_destinations ADD CONSTRAINT publication_destinations_status_check
    CHECK (status IN ('DRAFT','REQUESTED','PENDING_APPROVAL','READY','SCHEDULED','SUSPENDED','SENDING','SIMULATED','PUBLISHED','FAILED','UNKNOWN'));

-- The historical flag stays true for existing attempts; real attempts explicitly write false.
ALTER TABLE publication_attempts DROP CONSTRAINT publication_attempts_simulated_check;

CREATE TABLE real_publication_attempts (
    destination_id UUID PRIMARY KEY REFERENCES publication_destinations(id) ON DELETE CASCADE,
    attempt_key UUID NOT NULL UNIQUE,
    connection_revision BIGINT NOT NULL CHECK (connection_revision >= 0),
    instagram_user_id VARCHAR(100) NOT NULL CHECK (instagram_user_id ~ '^[0-9]{1,100}$'),
    container_id VARCHAR(100) CHECK (container_id IS NULL OR container_id ~ '^[0-9]{1,100}$'),
    state VARCHAR(30) NOT NULL CHECK (state IN ('CLAIMED','PREPARING','READY','PUBLISHING','UNKNOWN','PUBLISHED','FAILED','SUSPENDED')),
    started_at TIMESTAMPTZ NOT NULL,
    last_updated_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE real_publication_receipts (
    destination_id UUID PRIMARY KEY REFERENCES publication_destinations(id) ON DELETE CASCADE,
    instagram_user_id VARCHAR(100) NOT NULL CHECK (instagram_user_id ~ '^[0-9]{1,100}$'),
    meta_media_id VARCHAR(100) NOT NULL UNIQUE CHECK (meta_media_id ~ '^[0-9]{1,100}$'),
    published_at TIMESTAMPTZ NOT NULL,
    permalink TEXT
);

CREATE INDEX publication_destination_mode_history_idx ON publication_destinations(account_username,fingerprint,execution_mode)
    WHERE status IN ('SIMULATED','PUBLISHED','UNKNOWN','SENDING');
