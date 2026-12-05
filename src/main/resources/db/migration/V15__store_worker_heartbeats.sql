CREATE TABLE worker_heartbeats (
    name VARCHAR(30) PRIMARY KEY,
    last_attempt TIMESTAMP WITH TIME ZONE NOT NULL,
    last_success TIMESTAMP WITH TIME ZONE,
    failures INTEGER NOT NULL CHECK (failures >= 0)
);
