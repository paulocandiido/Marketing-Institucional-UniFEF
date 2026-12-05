"""Restore the saved service configuration after a failed, owner-authorized DB maintenance. Never restores/deletes rows."""
import datetime
import fcntl
import hashlib
import importlib.util
import json
import os
import pathlib
import re
import socket
import sys

sys.dont_write_bytecode=True
kit=pathlib.Path(__file__).resolve().parent
spec=importlib.util.spec_from_file_location('database_maintenance',kit/'harden-database.py')
module=importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


def recover(request,backup,backup_hash,jar_hash):
    operation=module.Maintenance(kit,request,backup,backup_hash,jar_hash)
    operation.stage='recover-service'
    state=operation.state
    if state.is_symlink() or not state.is_dir() or (state/'completed.json').exists():
        raise RuntimeError('Estado da manutencao exige conferencia.')
    saved=state/'runtime.env.before'
    saved_hba=state/'pg_hba.conf.before'
    for file in (saved,saved_hba):
        if file.is_symlink() or not file.is_file() or file.stat().st_uid!=0:
            raise RuntimeError('Configuracao anterior nao conferida.')
    old=saved.read_bytes()
    lines=old.decode('utf-8').splitlines()
    for line in ('MKOP_DB_URL=jdbc:postgresql://127.0.0.1:5432/mkoperation_staging','MKOP_DB_USERNAME=unifef_preview',
                 'MKOP_DB_MIGRATIONS_ENABLED=false','MKOP_BOOTSTRAP_ENABLED=false'):
        if lines.count(line)!=1:
            raise RuntimeError('Configuracao anterior divergente.')
    archive=module.path('/var/backups/unifef-comunica/unifef-preview-'+backup+'.ufbackup')
    receipt=json.loads(archive.with_suffix('.json').read_text())
    if receipt.get('backupId')!=backup or receipt.get('isolatedRestoreVerified') is not True or receipt.get('sha256')!=backup_hash or module.digest(archive)!=backup_hash:
        raise RuntimeError('Backup de retorno divergente.')
    if module.digest(module.path('/opt/unifef-comunica/mkoperation.jar'))!=jar_hash:
        raise RuntimeError('Versao da aplicacao mudou.')
    operation.command(['systemctl','start','postgresql@17-main'],timeout=90)
    if operation.pending():
        raise RuntimeError('Ha envios pendentes; nenhum retorno foi iniciado.')
    journal=operation.command(['journalctl','-u','unifef-comunica','-n','160','--no-pager','-o','cat'],allow_failure=True).stdout.decode('utf-8','replace').lower()
    findings={name:needle in journal for name,needle in {
        'schemaValidationFailed':'schema-validation', 'schemaPermissionDenied':'permission denied for schema',
        'databaseAuthenticationFailed':'password authentication failed', 'missingSchemaTables':'missing table',
        'applicationStartFailed':'application run failed'}.items()}
    before=json.loads(operation.sql("SELECT json_build_object('users',(SELECT count(*) FROM app_users),'courses',(SELECT count(*) FROM courses),'profiles',(SELECT count(*) FROM instagram_accounts),'publications',(SELECT count(*) FROM publications),'media',(SELECT count(*) FROM publication_media))"))
    operation.command(['systemctl','stop','unifef-comunica'],timeout=90)
    operation.sql("""BEGIN;
      ALTER ROLE unifef_preview LOGIN;
      ALTER ROLE unifef_preview SET search_path=public;
      GRANT USAGE,CREATE ON SCHEMA public TO unifef_preview;
      DO $$BEGIN IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='unifef_runtime') THEN ALTER ROLE unifef_runtime NOLOGIN; END IF; END$$;
      COMMIT;""")
    config=module.path('/etc/unifef-comunica/runtime.env')
    hba=module.path('/etc/postgresql/17/main/pg_hba.conf')
    module.atomic(config,old,config.lstat())
    module.atomic(hba,saved_hba.read_bytes(),hba.lstat())
    if operation.sql('SELECT count(*) FROM pg_hba_file_rules WHERE error IS NOT NULL')!='0' or operation.sql('SELECT pg_reload_conf()')!='t':
        raise RuntimeError('Autenticacao anterior exige conferencia.')
    operation.command(['systemctl','start','unifef-comunica'],timeout=90)
    operation.health()
    after=json.loads(operation.sql("SELECT json_build_object('users',(SELECT count(*) FROM app_users),'courses',(SELECT count(*) FROM courses),'profiles',(SELECT count(*) FROM instagram_accounts),'publications',(SELECT count(*) FROM publications),'media',(SELECT count(*) FROM publication_media))"))
    if before!=after:
        raise RuntimeError('Contagens precisam de conferencia.')
    report=dict(schemaVersion=1,maintenanceRequest=request,recoveredAtUtc=datetime.datetime.now(datetime.timezone.utc).isoformat(),
                applicationRecovered=True,counts=after,previousRuntimeRestored=True,journalIndicators=findings,
                installedJarSha256=jar_hash,postgresqlVersion=operation.sql('SHOW server_version'),hardeningComplete=False)
    (state/'service-recovered.json').write_text(json.dumps(report,indent=2),encoding='utf-8')
    print(json.dumps(report,indent=2))
    print('UNIFEF_DATABASE_SERVICE_RECOVERED_OK')


if __name__=='__main__':
    os.umask(0o077)
    try:
        if os.geteuid()!=0 or socket.gethostname().split('.')[0]!='vps73354' or not os.environ.get('SSH_CONNECTION'):
            raise RuntimeError('VPS inesperada.')
        if len(sys.argv)!=5 or any(not re.fullmatch(r'[a-f0-9]{32}' if i<2 else r'[a-f0-9]{64}',value) for i,value in enumerate(sys.argv[1:])):
            raise RuntimeError('Comprovantes inesperados.')
        with module.path('/var/lib/unifef-deployment/.instagram-test.lock').open('a') as lock:
            fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
            recover(*sys.argv[1:])
    except BaseException:
        print('Retomada nao confirmada. Banco e backup preservados; nao repita o instalador inicial.',file=sys.stderr)
        raise SystemExit(1)
