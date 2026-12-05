-- Additive preparation checkpoints; old receipts and attempts remain unchanged.
ALTER TABLE publication_destinations ADD COLUMN scheduled_execution BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE real_publication_attempts DROP CONSTRAINT real_publication_attempts_state_check;
ALTER TABLE real_publication_attempts ADD CONSTRAINT real_publication_attempts_state_check
    CHECK (state IN ('CLAIMED','PREPARING','ASSEMBLING','READY','PUBLISHING','UNKNOWN','PUBLISHED','FAILED','SUSPENDED'));

CREATE TABLE real_carousel_items (
    destination_id UUID NOT NULL REFERENCES real_publication_attempts(destination_id) ON DELETE CASCADE,
    position INTEGER NOT NULL CHECK (position BETWEEN 0 AND 9),
    attempt_key UUID NOT NULL,
    media_id UUID NOT NULL REFERENCES publication_media(id),
    container_id VARCHAR(100) NOT NULL CHECK (container_id ~ '^[0-9]{1,100}$'),
    PRIMARY KEY(destination_id,position),
    UNIQUE(destination_id,container_id)
);
