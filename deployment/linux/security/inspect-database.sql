BEGIN READ ONLY;
SET LOCAL statement_timeout='20s';
SET LOCAL lock_timeout='2s';
SELECT json_build_object(
 'settings',(SELECT json_object_agg(name,setting) FROM pg_settings WHERE name IN
   ('server_version','listen_addresses','port','password_encryption','fsync','synchronous_commit','full_page_writes','data_checksums','log_statement','log_parameter_max_length_on_error')),
 'database',(SELECT json_build_object('name',datname,'owner',pg_get_userbyid(datdba),'connectionsAllowed',datallowconn,'bytes',pg_database_size(oid)) FROM pg_database WHERE datname=current_database()),
 'loginRoles',(SELECT coalesce(json_agg(json_build_object('name',rolname,'superuser',rolsuper,'createRole',rolcreaterole,'createDatabase',rolcreatedb,'replication',rolreplication,'bypassRls',rolbypassrls,'canConnect',has_database_privilege(oid,current_database(),'CONNECT')) ORDER BY rolname),'[]') FROM pg_roles WHERE rolcanlogin),
 'applicationRole',(SELECT json_build_object('exists',true,'canLogin',rolcanlogin,'superuser',rolsuper,'createRole',rolcreaterole,'createDatabase',rolcreatedb,'replication',rolreplication,'bypassRls',rolbypassrls,'canCreateSchema',has_database_privilege(oid,current_database(),'CREATE'),'canCreateObjects',has_schema_privilege(oid,'public','CREATE'),'canAlterAudit',pg_has_role(oid,(SELECT relowner FROM pg_class WHERE oid='public.audit_logs'::regclass),'USAGE'),'canTruncateAudit',has_table_privilege(oid,'public.audit_logs','TRUNCATE'),'canUpdateAudit',has_table_privilege(oid,'public.audit_logs','UPDATE'),'canDeleteAudit',has_table_privilege(oid,'public.audit_logs','DELETE')) FROM pg_roles WHERE rolname=:'runtime_role'),
 'memberships',(SELECT coalesce(json_agg(json_build_object('member',member::regrole::text,'role',roleid::regrole::text,'adminOption',admin_option)),'[]') FROM pg_auth_members WHERE member IN (SELECT oid FROM pg_roles WHERE rolname IN (:'runtime_role','unifef_preview','unifef_runtime'))),
 'databasesWithConnectPrivilege',(SELECT coalesce(json_agg(datname ORDER BY datname),'[]') FROM pg_database WHERE datallowconn AND has_database_privilege(:'runtime_role',oid,'CONNECT')),
 'hbaRules',(SELECT coalesce(json_agg(json_build_object('line',line_number,'type',type,'database',database,'users',user_name,'address',address,'method',auth_method,'valid',error IS NULL) ORDER BY rule_number),'[]') FROM pg_hba_file_rules),
 'tables',(SELECT coalesce(json_agg(json_build_object('name',c.relname,'owner',pg_get_userbyid(c.relowner),'bytes',pg_total_relation_size(c.oid),'publicPrivileges',(SELECT count(*) FROM aclexplode(coalesce(c.relacl,acldefault('r',c.relowner))) WHERE grantee=0)) ORDER BY c.relname),'[]') FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname='public' AND c.relkind='r'),
 'integrity',json_build_object(
   'invalidConstraints',(SELECT count(*) FROM pg_constraint c JOIN pg_namespace n ON n.oid=c.connamespace WHERE n.nspname='public' AND NOT c.convalidated),
   'disabledTriggers',(SELECT count(*) FROM pg_trigger t JOIN pg_class c ON c.oid=t.tgrelid JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname='public' AND t.tgenabled='D'),
   'auditAppendOnlyTrigger',(SELECT count(*)=1 FROM pg_trigger WHERE tgrelid='public.audit_logs'::regclass AND tgname='audit_logs_append_only' AND tgenabled IN ('O','A')),
   'failedMigrations',(SELECT count(*) FROM flyway_schema_history WHERE NOT success),
   'migrationVersion',(SELECT max(installed_rank) FROM flyway_schema_history WHERE success),
   'nonBcryptPasswords',(SELECT count(*) FROM app_users WHERE NOT activation_pending AND password_hash !~ '^\$2[aby]\$[0-9]{2}\$[./A-Za-z0-9]{53}$'),
   'invalidMetaEnvelopes',(SELECT count(*) FROM instagram_connections WHERE token_ciphertext IS NOT NULL AND CASE WHEN octet_length(token_ciphertext)>=30 THEN get_byte(token_ciphertext,0)<>1 ELSE true END),
   'invalidMfaEnvelopes',(SELECT count(*) FROM user_second_factors WHERE octet_length(secret_ciphertext)<29),
   'invalidRecoveryTokenHashes',(SELECT count(*) FROM password_recovery_links WHERE token_hash !~ '^[a-f0-9]{64}$'),
   'invalidInvitationTokenHashes',(SELECT count(*) FROM user_invitations WHERE token_hash !~ '^[a-f0-9]{64}$'),
   'invalidMediaMetadata',(SELECT count(*) FROM publication_media WHERE octet_length(data)=0 OR digest !~ '^[a-f0-9]{64}$'),
   'activeManagementAccounts',(SELECT count(*) FROM app_users WHERE role='MANAGEMENT' AND active AND NOT activation_pending)),
 'counts',json_build_object('users',(SELECT count(*) FROM app_users),'courses',(SELECT count(*) FROM courses),'profiles',(SELECT count(*) FROM instagram_accounts),'publications',(SELECT count(*) FROM publications),'media',(SELECT count(*) FROM publication_media),'auditEvents',(SELECT count(*) FROM audit_logs)),
 'mediaBytes',(SELECT coalesce(sum(octet_length(data)),0) FROM publication_media)
);
ROLLBACK;
