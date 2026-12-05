\set ON_ERROR_STOP on
-- Both names change in one transaction, from a separate control connection.
BEGIN;
SELECT set_config('unifef.incoming', :'incoming', true);
SELECT set_config('unifef.outgoing', :'outgoing', true);
SELECT set_config('unifef.current_oid', :'current_oid', true);
SELECT set_config('unifef.incoming_oid', :'incoming_oid', true);
SELECT set_config('unifef.swap_mode', :'swap_mode', true);
DO $$
DECLARE incoming_name text:=current_setting('unifef.incoming');
        outgoing_name text:=current_setting('unifef.outgoing');
        operation text:=current_setting('unifef.swap_mode'); expected_owner text;
BEGIN
  IF current_database()<>'postgres' OR current_user<>'postgres' THEN RAISE EXCEPTION 'Control connection required'; END IF;
  IF operation='apply' AND incoming_name ~ '^unifef_reset_[a-f0-9]{32}$'
     AND outgoing_name='unifef_before_reset_'||substring(incoming_name from 14) THEN
    expected_owner:='unifef_preview';
  ELSIF operation='rollback' AND incoming_name ~ '^unifef_before_reset_[a-f0-9]{32}$'
     AND outgoing_name='unifef_reset_'||substring(incoming_name from 21) THEN
    expected_owner:='postgres';
  ELSE RAISE EXCEPTION 'Names outside the presentation operation'; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_database WHERE datname='mkoperation_staging'
       AND oid=current_setting('unifef.current_oid')::oid AND pg_get_userbyid(datdba)='unifef_preview' AND NOT datistemplate)
     OR NOT EXISTS (SELECT 1 FROM pg_database WHERE datname=incoming_name
       AND oid=current_setting('unifef.incoming_oid')::oid AND pg_get_userbyid(datdba)=expected_owner AND NOT datistemplate)
     OR EXISTS (SELECT 1 FROM pg_database WHERE datname=outgoing_name) THEN
    RAISE EXCEPTION 'Database identity changed; nothing swapped';
  END IF;
  EXECUTE 'ALTER DATABASE mkoperation_staging ALLOW_CONNECTIONS false';
  EXECUTE format('ALTER DATABASE %I ALLOW_CONNECTIONS false',incoming_name);
  PERFORM pg_terminate_backend(pid) FROM pg_stat_activity
    WHERE datname IN ('mkoperation_staging',incoming_name) AND pid<>pg_backend_pid();
  EXECUTE format('ALTER DATABASE mkoperation_staging RENAME TO %I',outgoing_name);
  EXECUTE format('ALTER DATABASE %I RENAME TO mkoperation_staging',incoming_name);
  EXECUTE format('ALTER DATABASE %I OWNER TO postgres',outgoing_name);
  EXECUTE 'ALTER DATABASE mkoperation_staging OWNER TO unifef_preview';
  EXECUTE 'ALTER DATABASE mkoperation_staging ALLOW_CONNECTIONS true';
END $$;
COMMIT;
