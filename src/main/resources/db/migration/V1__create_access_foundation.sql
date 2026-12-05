-- PostgreSQL 17. UUIDs and timestamps are supplied by the application.
-- No users, credentials, or course data are seeded.

CREATE TABLE app_users (
    id UUID PRIMARY KEY,
    name VARCHAR(150) NOT NULL,
    username VARCHAR(100) NOT NULL,
    email VARCHAR(254) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(30) NOT NULL,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL,
    access_version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT app_users_name_not_blank CHECK (BTRIM(name) <> ''),
    CONSTRAINT app_users_username_normalized CHECK (
        username <> '' AND username = LOWER(BTRIM(username))
    ),
    CONSTRAINT app_users_username_unique UNIQUE (username),
    CONSTRAINT app_users_email_normalized CHECK (
        email <> '' AND email = LOWER(BTRIM(email))
    ),
    CONSTRAINT app_users_email_unique UNIQUE (email),
    CONSTRAINT app_users_password_hash_not_blank CHECK (BTRIM(password_hash) <> ''),
    CONSTRAINT app_users_role_valid CHECK (
        role IN ('MANAGEMENT', 'MARKETING', 'COORDINATION')
    ),
    CONSTRAINT app_users_version_nonnegative CHECK (version >= 0),
    CONSTRAINT app_users_access_version_nonnegative CHECK (access_version >= 0)
);

CREATE TABLE courses (
    id UUID PRIMARY KEY,
    name VARCHAR(150) NOT NULL,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL,
    CONSTRAINT courses_name_not_blank CHECK (BTRIM(name) <> ''),
    CONSTRAINT courses_version_nonnegative CHECK (version >= 0)
);

CREATE TABLE user_courses (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    course_id UUID NOT NULL,
    CONSTRAINT user_courses_user_fk FOREIGN KEY (user_id) REFERENCES app_users (id),
    CONSTRAINT user_courses_course_fk FOREIGN KEY (course_id) REFERENCES courses (id),
    CONSTRAINT user_courses_user_course_unique UNIQUE (user_id, course_id)
);

-- The unique constraint already indexes user_id as its leading column.
CREATE INDEX user_courses_course_idx ON user_courses (course_id);

CREATE TABLE audit_logs (
    id UUID PRIMARY KEY,
    actor_id UUID,
    action VARCHAR(80) NOT NULL,
    resource_type VARCHAR(80) NOT NULL,
    resource_id UUID NOT NULL,
    details VARCHAR(1000) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT audit_logs_action_not_blank CHECK (BTRIM(action) <> ''),
    CONSTRAINT audit_logs_resource_type_not_blank CHECK (BTRIM(resource_type) <> '')
);

-- Preserve the actor identifier independently of the user record lifecycle.
CREATE INDEX audit_logs_actor_time_idx ON audit_logs (actor_id, created_at);
CREATE INDEX audit_logs_resource_time_idx
    ON audit_logs (resource_type, resource_id, created_at);
CREATE INDEX audit_logs_created_at_idx ON audit_logs (created_at);

CREATE FUNCTION reject_audit_log_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'Audit entries cannot be changed or removed'
        USING ERRCODE = '42501';
END;
$$;

-- Statement-level protection also covers bulk operations and TRUNCATE.
CREATE TRIGGER audit_logs_append_only
    BEFORE UPDATE OR DELETE OR TRUNCATE ON audit_logs
    FOR EACH STATEMENT EXECUTE FUNCTION reject_audit_log_mutation();
