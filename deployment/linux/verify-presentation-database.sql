\set ON_ERROR_STOP on
BEGIN;
SELECT set_config('unifef.keep_username', :'keep_username', true);
DO $$
DECLARE item record; total bigint;
BEGIN
  IF current_database() !~ '^unifef_reset_[a-f0-9]{32}$'
     OR current_setting('unifef.keep_username') <> 'paulo.candido' THEN
    RAISE EXCEPTION 'Unexpected presentation database or account';
  END IF;
  IF (SELECT count(*) FROM public.app_users) <> 1
     OR NOT EXISTS (SELECT 1 FROM public.app_users WHERE username='paulo.candido'
       AND role='MANAGEMENT' AND active AND NOT activation_pending) THEN
    RAISE EXCEPTION 'Personal management access not preserved';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM public.flyway_schema_history)
     OR EXISTS (SELECT 1 FROM public.flyway_schema_history WHERE NOT success) THEN
    RAISE EXCEPTION 'Migration history invalid';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_trigger WHERE tgrelid='public.audit_logs'::regclass
       AND tgname='audit_logs_append_only' AND tgenabled='O') THEN
    RAISE EXCEPTION 'Audit protection missing';
  END IF;
  FOR item IN SELECT tablename FROM pg_tables WHERE schemaname='public'
    AND tablename NOT IN ('app_users','flyway_schema_history','user_second_factors','management_recovery_keys') LOOP
    EXECUTE format('SELECT count(*) FROM public.%I',item.tablename) INTO total;
    IF total <> 0 THEN RAISE EXCEPTION 'Candidate contains data in %',item.tablename; END IF;
  END LOOP;
  IF EXISTS (SELECT 1 FROM public.user_second_factors f LEFT JOIN public.app_users u ON u.id=f.user_id WHERE u.id IS NULL)
     OR EXISTS (SELECT 1 FROM public.management_recovery_keys k LEFT JOIN public.app_users u ON u.id=k.user_id WHERE u.id IS NULL) THEN
    RAISE EXCEPTION 'Unexpected account security data';
  END IF;
END $$;
COMMIT;
