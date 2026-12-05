-- Administrative maintenance only. No application records are modified.
-- The historical owner stays NOLOGIN; the service receives DML, not ownership.
BEGIN;
SET LOCAL lock_timeout='3s';
SET LOCAL statement_timeout='30s';
DO $guard$
DECLARE
    expected text[]:=ARRAY['app_users','audit_logs','courses','flyway_schema_history','instagram_accounts',
      'instagram_connections','instagram_oauth_states','management_recovery_keys','notification_reads',
      'password_recovery_links','publication_attempts','publication_destinations','publication_media',
      'publication_review_comments','publications','real_carousel_items','real_publication_attempts',
      'real_publication_receipts','simulated_publication_receipts','user_courses','user_invitations',
      'user_second_factors','worker_heartbeats'];
    actual text[];
    verifier text;
BEGIN
    IF current_user<>'postgres' OR NOT (current_database()='mkoperation_staging'
       OR current_database() ~ '^mkoperation_test_[a-z0-9_]+$'
       OR current_database() ~ '^unifef_reset_[a-f0-9]{32}$')
       OR NOT pg_try_advisory_xact_lock(7913372427) THEN
        RAISE EXCEPTION 'Unexpected database, administrator or concurrent maintenance';
    END IF;
    IF NOT EXISTS(SELECT 1 FROM pg_database WHERE datname=current_database() AND pg_get_userbyid(datdba)='unifef_preview')
       OR NOT EXISTS(SELECT 1 FROM pg_roles WHERE rolname='unifef_preview'
         AND NOT (rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls)) THEN
        RAISE EXCEPTION 'Unexpected application owner';
    END IF;
    SELECT array_agg(relname::text ORDER BY relname) INTO actual FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
      WHERE n.nspname='public' AND c.relkind IN ('r','p');
    SELECT array_agg(item ORDER BY item) INTO expected FROM unnest(expected) item;
    IF actual IS DISTINCT FROM expected OR EXISTS(SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
       WHERE n.nspname='public' AND c.relkind IN ('r','p','S') AND pg_get_userbyid(c.relowner)<>'unifef_preview') THEN
        RAISE EXCEPTION 'Unexpected schema or table ownership; inspect before changing privileges';
    END IF;
    IF EXISTS(SELECT 1 FROM pg_auth_members WHERE member IN (SELECT oid FROM pg_roles WHERE rolname IN ('unifef_preview','unifef_runtime'))
       OR roleid IN (SELECT oid FROM pg_roles WHERE rolname IN ('unifef_preview','unifef_runtime'))) THEN
        RAISE EXCEPTION 'Unexpected role membership';
    END IF;
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='unifef_runtime') THEN
        IF NOT EXISTS(SELECT 1 FROM pg_roles WHERE rolname='unifef_runtime'
           AND NOT (rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls)
           AND shobj_description(oid,'pg_authid')='UniFEF restricted runtime v1')
           OR EXISTS(SELECT 1 FROM pg_shdepend WHERE refclassid='pg_authid'::regclass
             AND refobjid=(SELECT oid FROM pg_roles WHERE rolname='unifef_runtime') AND deptype='o') THEN
            RAISE EXCEPTION 'Existing runtime role is not recognized or owns objects';
        END IF;
    ELSE
        -- Reuse the existing SCRAM verifier internally; no password is selected into the report or exported.
        SELECT rolpassword INTO verifier FROM pg_authid WHERE rolname='unifef_preview';
        IF verifier IS NULL OR verifier NOT LIKE 'SCRAM-SHA-256$%' THEN
            RAISE EXCEPTION 'Existing service credential must use SCRAM';
        END IF;
        EXECUTE format('CREATE ROLE unifef_runtime LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD %L',verifier);
        COMMENT ON ROLE unifef_runtime IS 'UniFEF restricted runtime v1';
    END IF;
END;
$guard$;
ALTER ROLE unifef_runtime LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
-- pg_catalog is implicitly searched first; public must remain current_schema() for Hibernate.
ALTER ROLE unifef_runtime SET search_path=public;
ALTER ROLE unifef_preview NOLOGIN;
REVOKE ALL ON SCHEMA public FROM PUBLIC,unifef_runtime;
GRANT USAGE ON SCHEMA public TO unifef_runtime;
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM PUBLIC,unifef_runtime;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA public FROM PUBLIC,unifef_runtime;
REVOKE ALL ON ALL FUNCTIONS IN SCHEMA public FROM PUBLIC,unifef_runtime;
GRANT SELECT,INSERT,UPDATE,DELETE ON app_users,courses,user_courses,instagram_accounts,publications,
  publication_media,publication_destinations,simulated_publication_receipts,publication_attempts,
  instagram_connections,instagram_oauth_states,real_publication_attempts,real_publication_receipts,
  real_carousel_items,user_invitations,password_recovery_links,management_recovery_keys,
  notification_reads,publication_review_comments,user_second_factors,worker_heartbeats TO unifef_runtime;
GRANT SELECT,INSERT ON audit_logs TO unifef_runtime;
GRANT SELECT ON flyway_schema_history TO unifef_runtime;
GRANT USAGE,SELECT ON ALL SEQUENCES IN SCHEMA public TO unifef_runtime;
ALTER DEFAULT PRIVILEGES FOR ROLE unifef_preview REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
DO $database$
BEGIN
    EXECUTE format('REVOKE ALL ON DATABASE %I FROM PUBLIC,unifef_runtime',current_database());
    EXECUTE format('GRANT CONNECT ON DATABASE %I TO unifef_runtime',current_database());
    IF EXISTS(SELECT 1 FROM pg_roles WHERE rolcanlogin AND NOT rolsuper AND rolname<>'unifef_runtime'
       AND has_database_privilege(oid,current_database(),'CONNECT')) THEN
        RAISE EXCEPTION 'Unexpected additional database access; inspect before proceeding';
    END IF;
END;
$database$;
COMMIT;
