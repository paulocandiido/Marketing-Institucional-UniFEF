ALTER TABLE app_users ADD COLUMN can_publish BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE app_users ADD COLUMN marketing_lead BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE app_users ADD COLUMN publishing_version BIGINT NOT NULL DEFAULT 0 CHECK (publishing_version >= 0);
ALTER TABLE app_users ADD CONSTRAINT marketing_permissions_role CHECK (
    role = 'MARKETING' OR (NOT can_publish AND NOT marketing_lead)
);

CREATE TABLE publications (
    id UUID PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    format VARCHAR(20) NOT NULL CHECK (format IN ('POST','CAROUSEL','STORY')),
    caption VARCHAR(5000) NOT NULL,
    creator_id UUID NOT NULL REFERENCES app_users(id),
    origin_role VARCHAR(30) NOT NULL CHECK (origin_role IN ('MARKETING','COORDINATION')),
    source_course_id UUID REFERENCES courses(id),
    content_revision BIGINT NOT NULL CHECK (content_revision > 0),
    created_at TIMESTAMPTZ NOT NULL,
    CHECK ((origin_role='COORDINATION' AND source_course_id IS NOT NULL)
        OR (origin_role='MARKETING' AND source_course_id IS NULL))
);
CREATE INDEX publications_creator_idx ON publications(creator_id, created_at DESC);

CREATE TABLE publication_media (
    id UUID PRIMARY KEY,
    publication_id UUID NOT NULL REFERENCES publications(id),
    content_revision BIGINT NOT NULL,
    position INTEGER NOT NULL CHECK (position >= 0),
    content_type VARCHAR(50) NOT NULL CHECK (content_type IN ('image/png','image/jpeg')),
    data BYTEA NOT NULL,
    digest VARCHAR(64) NOT NULL,
    UNIQUE(publication_id, content_revision, position)
);

CREATE TABLE publication_destinations (
    id UUID PRIMARY KEY,
    publication_id UUID NOT NULL REFERENCES publications(id),
    account_id UUID NOT NULL REFERENCES instagram_accounts(id),
    content_revision BIGINT NOT NULL,
    current BOOLEAN NOT NULL DEFAULT true,
    caption VARCHAR(5000) NOT NULL,
    fingerprint VARCHAR(64) NOT NULL,
    required_approver VARCHAR(30) NOT NULL CHECK (required_approver IN ('NONE','MANAGEMENT','COORDINATION')),
    approval VARCHAR(30) NOT NULL CHECK (approval IN ('NOT_REQUIRED','PENDING','APPROVED','REJECTED')),
    approved_revision BIGINT,
    approved_by UUID REFERENCES app_users(id),
    approval_reason VARCHAR(1000),
    approved_at TIMESTAMPTZ,
    status VARCHAR(30) NOT NULL CHECK (status IN ('DRAFT','PENDING_APPROVAL','READY','SCHEDULED','SUSPENDED','SENDING','SIMULATED','FAILED','UNKNOWN')),
    scheduled_at TIMESTAMPTZ,
    confirmed_by UUID REFERENCES app_users(id),
    confirmed_access_version BIGINT,
    confirmed_publishing_version BIGINT,
    confirmed_revision BIGINT,
    duplicate_acknowledged BOOLEAN NOT NULL DEFAULT false,
    simulation_outcome VARCHAR(20) NOT NULL DEFAULT 'SUCCESS' CHECK (simulation_outcome IN ('SUCCESS','FAILURE','UNKNOWN')),
    simulation_id UUID,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    last_attempt_at TIMESTAMPTZ,
    problem VARCHAR(1000),
    UNIQUE(publication_id, content_revision, account_id)
);
CREATE INDEX publication_destination_publication_idx ON publication_destinations(publication_id, current);
CREATE INDEX publication_destination_account_idx ON publication_destinations(account_id);
CREATE INDEX publication_destination_due_idx ON publication_destinations(scheduled_at) WHERE current AND status='SCHEDULED';
CREATE INDEX publication_destination_duplicate_idx ON publication_destinations(account_id, fingerprint) WHERE status='SIMULATED';

CREATE TABLE simulated_publication_receipts (
    destination_id UUID PRIMARY KEY REFERENCES publication_destinations(id),
    simulation_id UUID NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL
);
CREATE TABLE publication_attempts (
    id UUID PRIMARY KEY,
    destination_id UUID NOT NULL REFERENCES publication_destinations(id),
    status VARCHAR(30) NOT NULL,
    stage VARCHAR(40) NOT NULL,
    code VARCHAR(80) NOT NULL,
    message VARCHAR(1000) NOT NULL,
    attempted_at TIMESTAMPTZ NOT NULL,
    simulated BOOLEAN NOT NULL DEFAULT true CHECK (simulated)
);
CREATE INDEX publication_attempt_destination_idx ON publication_attempts(destination_id, attempted_at);
