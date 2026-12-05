"""Owner-authorized PostgreSQL maintenance. Root/SSH only; no user/media rows are edited."""
import datetime
import fcntl
import hashlib
import json
import os
import pathlib
import re
import signal
import socket
import stat
import subprocess
import sys
import time
import urllib.error
import urllib.request

BASE = pathlib.Path('/')
PG = ['runuser', '-u', 'postgres', '--', '/usr/lib/postgresql/17/bin/psql', '-X', '-qAt', '--no-password',
      '-h', '/var/run/postgresql', '-p', '5432', '-d', 'mkoperation_staging', '-v', 'ON_ERROR_STOP=1']
HBA_BLOCK = ('# BEGIN UNIFEF DATABASE RUNTIME V1\n'
             'local all unifef_runtime reject\n'
             'host mkoperation_staging unifef_runtime 127.0.0.1/32 scram-sha-256\n'
             'host all unifef_runtime all reject\n'
             '# END UNIFEF DATABASE RUNTIME V1\n')


def path(name):
    return BASE / name.lstrip('/')


def digest(file):
    if file.is_symlink() or not file.is_file():
        raise RuntimeError('Arquivo ausente ou simbolico.')
    with file.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def atomic(file, content, metadata):
    candidate = file.with_name('.unifef-' + file.name + '-' + str(os.getpid()))
    descriptor = os.open(candidate, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    try:
        with os.fdopen(descriptor, 'wb') as stream:
            stream.write(content)
            stream.flush()
            os.fsync(stream.fileno())
            os.fchmod(stream.fileno(), stat.S_IMODE(metadata.st_mode))
            os.fchown(stream.fileno(), metadata.st_uid, metadata.st_gid)
        os.replace(candidate, file)
        parent = os.open(file.parent, os.O_RDONLY | os.O_DIRECTORY)
        try:
            os.fsync(parent)
        finally:
            os.close(parent)
    finally:
        if candidate.exists():
            candidate.unlink()


def with_hba_block(text):
    if '# BEGIN UNIFEF DATABASE RUNTIME V1' in text or '# END UNIFEF DATABASE RUNTIME V1' in text:
        if not text.startswith(HBA_BLOCK):
            raise RuntimeError('Bloco HBA existente exige conferencia.')
        return text
    return HBA_BLOCK + text


class Maintenance:
    def __init__(self, kit, request, backup, backup_hash, jar_hash):
        self.kit, self.request, self.backup, self.backup_hash, self.jar_hash = kit, request, backup, backup_hash, jar_hash
        self.state = path('/var/lib/unifef-deployment/database-security-' + request)
        self.log = None
        self.stopped = False
        self.db_changed = False
        self.files_changed = False
        self.old_owner_login = True
        self.old_runtime_login = False
        self.stage = 'preflight'

    def command(self, args, data=None, timeout=30, env=None, allow_failure=False):
        result = subprocess.run(args, input=data, capture_output=True, timeout=timeout, cwd='/', env=env, check=False)
        if self.log is not None:
            # Keep errors private: a PostgreSQL error context could contain a credential verifier.
            self.log.write(result.stdout + result.stderr)
            self.log.flush()
        if result.returncode and not allow_failure:
            raise RuntimeError('Etapa indisponivel: ' + self.stage)
        return result

    def sql(self, text):
        return self.command(PG, data=text.encode('utf-8'), timeout=90).stdout.decode('utf-8').strip()

    def pending(self):
        return self.sql("SELECT count(*) FROM publication_destinations WHERE current AND execution_mode='REAL' AND status IN ('SENDING','SCHEDULED')") != '0'

    def health(self):
        for _ in range(60):
            try:
                opener=urllib.request.build_opener(urllib.request.ProxyHandler({}))
                with opener.open('http://127.0.0.1:8080/api/runtime', timeout=3) as response:
                    report = json.load(response)
                if report.get('needsSetup') is False and report.get('localDemo') is False:
                    return
            except (OSError, ValueError):
                pass
            time.sleep(2)
        raise RuntimeError('Aplicacao nao retomou.')

    def authenticate_runtime(self, database, expect_success):
        credential = path('/etc/unifef-comunica/credentials/MKOP_DB_PASSWORD')
        metadata = credential.lstat()
        if credential.is_symlink() or metadata.st_uid != 0 or stat.S_IMODE(metadata.st_mode) != 0o600:
            raise RuntimeError('Protecao da credencial divergente.')
        password = credential.read_text()
        if len(password) < 16 or '\x00' in password or '\n' in password:
            raise RuntimeError('Credencial do servico inesperada.')
        environment = {k: v for k, v in os.environ.items() if not k.upper().startswith('PG')}
        environment['PGPASSWORD'] = password
        args = ['/usr/lib/postgresql/17/bin/psql', '-X', '-qAt', '--no-password', '-h', '127.0.0.1', '-p', '5432',
                '-U', 'unifef_runtime', '-d', database, '-v', 'ON_ERROR_STOP=1']
        result = self.command(args, data=b'SELECT current_user;', env=environment, allow_failure=True)
        if expect_success:
            if result.returncode or result.stdout.strip() != b'unifef_runtime':
                raise RuntimeError('Autenticacao restrita nao confirmada.')
        elif result.returncode == 0:
            raise RuntimeError('Acesso a outro banco nao foi bloqueado.')

    def preflight(self):
        config = path('/etc/unifef-comunica/runtime.env')
        hba = path('/etc/postgresql/17/main/pg_hba.conf')
        self.config_meta, self.hba_meta = config.lstat(), hba.lstat()
        if config.is_symlink() or hba.is_symlink() or self.config_meta.st_uid != 0 or stat.S_IMODE(self.config_meta.st_mode) != 0o600:
            raise RuntimeError('Caminhos privados inesperados.')
        self.old_config, self.old_hba = config.read_bytes(), hba.read_bytes()
        self.values = {}
        for line in self.old_config.decode('utf-8').splitlines():
            key, equals, value = line.partition('=')
            if equals:
                if key in self.values:
                    raise RuntimeError('Configuracao duplicada.')
                self.values[key] = value
        required = {'MKOP_DB_URL': 'jdbc:postgresql://127.0.0.1:5432/mkoperation_staging',
                    'MKOP_DB_MIGRATIONS_ENABLED': 'false', 'MKOP_BOOTSTRAP_ENABLED': 'false'}
        if any(self.values.get(k) != v for k, v in required.items()) or self.values.get('MKOP_DB_USERNAME') not in ('unifef_preview', 'unifef_runtime'):
            raise RuntimeError('Configuracao do banco divergente.')
        origin = self.values.get('MKOP_PUBLIC_ORIGIN', '')
        if not re.fullmatch(r'https://[A-Za-z0-9.-]+', origin):
            raise RuntimeError('Origem HTTPS inesperada.')
        if digest(path('/opt/unifef-comunica/mkoperation.jar')) != self.jar_hash or not path('/var/lib/unifef-deployment/preview.completed').is_file():
            raise RuntimeError('Versao da aplicacao divergente.')
        self.command(['systemctl', 'is-active', '--quiet', 'unifef-comunica', 'postgresql@17-main', 'caddy'])
        settings = json.loads(self.sql("SELECT json_build_object('listen',current_setting('listen_addresses'),'hba',current_setting('hba_file'),'version',current_setting('server_version_num'))"))
        if settings['listen'] != '127.0.0.1' or settings['hba'] != '/etc/postgresql/17/main/pg_hba.conf' or not 170000 <= int(settings['version']) < 180000:
            raise RuntimeError('Cluster PostgreSQL divergente.')
        if self.sql("SELECT count(*) FROM pg_extension WHERE extname<>'plpgsql'") != '0':
            raise RuntimeError('Extensoes PostgreSQL precisam de conferencia antes da atualizacao.')
        role_state = json.loads(self.sql("SELECT json_build_object('ownerLogin',(SELECT rolcanlogin FROM pg_roles WHERE rolname='unifef_preview'),'runtimeLogin',coalesce((SELECT rolcanlogin FROM pg_roles WHERE rolname='unifef_runtime'),false))"))
        self.old_owner_login, self.old_runtime_login = role_state['ownerLogin'], role_state['runtimeLogin']
        if type(self.old_owner_login) is not bool or type(self.old_runtime_login) is not bool:
            raise RuntimeError('Identidade dos papeis divergente.')
        backup_dir = path('/var/backups/unifef-comunica')
        receipt_file = backup_dir / ('unifef-preview-' + self.backup + '.json')
        if receipt_file.is_symlink():
            raise RuntimeError('Comprovante inesperado.')
        receipt = json.loads(receipt_file.read_text())
        age = (datetime.datetime.now(datetime.timezone.utc) - datetime.datetime.fromisoformat(receipt['createdAt'])).total_seconds()
        expected = {'backupId': self.backup, 'sha256': self.backup_hash, 'databaseName': 'mkoperation_staging',
                    'cryptoRoundTripVerified': True, 'isolatedRestoreVerified': True, 'liveDatabaseReplaced': False}
        if any(type(receipt.get(k)) is not type(v) or receipt.get(k) != v for k, v in expected.items()) or not 0 <= age <= 7200:
            raise RuntimeError('Backup recente e restaurado necessario.')
        if digest(backup_dir / ('unifef-preview-' + self.backup + '.ufbackup')) != self.backup_hash or self.pending():
            raise RuntimeError('Confira o backup e conclua os envios/agendamentos antes da manutencao.')
        self.new_hba = with_hba_block(self.old_hba.decode('utf-8')).encode('utf-8')
        self.new_config = re.sub(rb'(?m)^MKOP_DB_USERNAME=[^\r\n]+', b'MKOP_DB_USERNAME=unifef_runtime', self.old_config)

    def upgrade_postgresql(self):
        self.stage = 'postgresql-update'
        print('Atualizando somente pacotes PostgreSQL 17; mantenha este terminal aberto.', flush=True)
        self.command(['apt-get', 'update'], timeout=300)
        policy = self.command(['apt-cache', 'policy', 'postgresql-17'], env=dict(os.environ,LC_ALL='C')).stdout.decode('utf-8')
        candidate = re.search(r'(?m)^\s*Candidate:\s+(17\.([0-9]+)[^\s]*)$', policy)
        if not candidate or int(candidate[2]) < 12:
            raise RuntimeError('Repositorio ainda nao oferece PostgreSQL 17.12 ou posterior da serie 17.')
        environment = dict(os.environ, DEBIAN_FRONTEND='noninteractive', LC_ALL='C', NEEDRESTART_MODE='l')
        self.command(['apt-get', 'install', '-y', '--only-upgrade', 'postgresql-17', 'postgresql-client-17', 'libpq5'], timeout=600, env=environment)
        self.command(['systemctl', 'restart', 'postgresql@17-main'], timeout=90)
        version = int(self.sql("SELECT current_setting('server_version_num')"))
        if not 170012 <= version < 180000:
            raise RuntimeError('Atualizacao da serie 17 nao confirmada.')
        self.pg_version = self.sql('SHOW server_version')

    def rollback(self):
        if not self.stopped:
            return
        self.command(['systemctl', 'start', 'postgresql@17-main'], timeout=90, allow_failure=True)
        if self.files_changed:
            atomic(path('/etc/unifef-comunica/runtime.env'), self.old_config, self.config_meta)
            atomic(path('/etc/postgresql/17/main/pg_hba.conf'), self.old_hba, self.hba_meta)
            self.sql('SELECT pg_reload_conf()')
        if self.db_changed:
            owner = 'LOGIN' if self.old_owner_login else 'NOLOGIN'
            runtime = 'LOGIN' if self.old_runtime_login else 'NOLOGIN'
            self.sql('GRANT USAGE,CREATE ON SCHEMA public TO unifef_preview; ALTER ROLE unifef_preview SET search_path=public; ALTER ROLE unifef_preview ' + owner + "; DO $$BEGIN IF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='unifef_runtime') THEN ALTER ROLE unifef_runtime " + runtime + '; END IF; END$$;')
        self.command(['systemctl', 'start', 'unifef-comunica'], timeout=90)
        self.health()
        print('Configuracao de acesso anterior retomada. Os dados foram preservados; confira a etapa antes de repetir.', flush=True)

    def apply(self):
        self.preflight()
        self.state.mkdir(mode=0o700)
        with (self.state / 'private-maintenance.log').open('xb') as self.log:
            os.chmod(self.state / 'private-maintenance.log', 0o600)
            (self.state / 'runtime.env.before').write_bytes(self.old_config)
            (self.state / 'pg_hba.conf.before').write_bytes(self.old_hba)
            try:
                self.stage = 'stop-application'
                self.stopped = True
                self.command(['systemctl', 'stop', 'unifef-comunica'], timeout=90)
                if self.pending():
                    raise RuntimeError('Um envio iniciou; manutencao cancelada.')
                self.upgrade_postgresql()
                self.stage = 'restrict-database-role'
                print('Separando permissao de operacao e administracao do banco...', flush=True)
                counts_sql="SELECT json_build_object('users',(SELECT count(*) FROM app_users),'courses',(SELECT count(*) FROM courses),'profiles',(SELECT count(*) FROM instagram_accounts),'publications',(SELECT count(*) FROM publications),'media',(SELECT count(*) FROM publication_media),'auditEvents',(SELECT count(*) FROM audit_logs))"
                before=json.loads(self.sql(counts_sql))
                self.db_changed = True
                self.sql((self.kit / 'database-runtime-privileges.sql').read_text())
                if json.loads(self.sql(counts_sql)) != before:
                    raise RuntimeError('Contagens mudaram durante a manutencao.')
                self.stage = 'restrict-connections'
                self.files_changed = True
                atomic(path('/etc/postgresql/17/main/pg_hba.conf'), self.new_hba, self.hba_meta)
                if self.sql('SELECT count(*) FROM pg_hba_file_rules WHERE error IS NOT NULL') != '0' or self.sql('SELECT pg_reload_conf()') != 't':
                    raise RuntimeError('Validacao da autenticacao PostgreSQL falhou.')
                atomic(path('/etc/unifef-comunica/runtime.env'), self.new_config, self.config_meta)
                self.stage = 'verify-restricted-login'
                for _ in range(5):
                    try:
                        self.authenticate_runtime('mkoperation_staging', True)
                        self.authenticate_runtime('postgres', False)
                        break
                    except RuntimeError:
                        time.sleep(1)
                else:
                    raise RuntimeError('Nova autenticacao nao confirmada.')
                self.command(['systemctl', 'start', 'unifef-comunica'], timeout=90)
                self.health()
                self.stage = 'verify-storage'
                report_text = self.command(['python3', str(self.kit / 'inspect-database.py')], timeout=100).stdout.decode('utf-8')
                marker = 'UNIFEF_DATABASE_READ_DIAGNOSTIC_OK'
                report = json.loads(report_text[:report_text.rfind(marker)])
                if report.get('runtimeRole') != 'unifef_runtime' or any(report['applicationRole'].get(k) is not False for k in
                    ('superuser','createRole','createDatabase','replication','bypassRls','canCreateSchema','canCreateObjects','canAlterAudit','canTruncateAudit','canUpdateAudit','canDeleteAudit')):
                    raise RuntimeError('Permissoes restritas nao confirmadas.')
                integrity=report['integrity']
                if integrity.get('auditAppendOnlyTrigger') is not True or integrity.get('activeManagementAccounts',0)<1 or any(integrity.get(k)!=0 for k in
                    ('invalidConstraints','disabledTriggers','failedMigrations','nonBcryptPasswords','invalidMetaEnvelopes','invalidMfaEnvelopes','invalidRecoveryTokenHashes','invalidInvitationTokenHashes','invalidMediaMetadata')):
                    raise RuntimeError('Integridade precisa de conferencia.')
                if digest(path('/opt/unifef-comunica/mkoperation.jar')) != self.jar_hash:
                    raise RuntimeError('A aplicacao mudou durante a manutencao.')
                report.update(maintenanceRequest=self.request, backupId=self.backup, backupSha256=self.backup_hash,
                              otherDatabaseDenied=True, postgresqlUpdated=True)
                (self.state / 'completed.json').write_text(json.dumps(report, indent=2), encoding='utf-8')
                print('UNIFEF_DATABASE_SECURITY_REPORT_BEGIN')
                print(json.dumps(report, indent=2))
                print('UNIFEF_DATABASE_SECURITY_APPLIED_OK', flush=True)
            except BaseException:
                try:
                    self.rollback()
                except BaseException:
                    print('Retorno automatico nao confirmado. Use o console administrativo; nao repita o instalador inicial.', file=sys.stderr)
                raise
            finally:
                self.log = None


if __name__ == '__main__':
    os.umask(0o077)
    maintenance = None
    try:
        if os.geteuid() != 0 or socket.gethostname().split('.')[0] != 'vps73354' or not os.environ.get('SSH_CONNECTION'):
            raise RuntimeError('Use o SSH administrativo conferido.')
        if len(sys.argv) != 5 or any(not re.fullmatch(r'[a-f0-9]{32}' if i < 2 else r'[a-f0-9]{64}', value) for i, value in enumerate(sys.argv[1:])):
            raise RuntimeError('Comprovantes inesperados.')
        signal.signal(signal.SIGTERM, lambda *_: (_ for _ in ()).throw(InterruptedError()))
        signal.signal(signal.SIGHUP, lambda *_: (_ for _ in ()).throw(InterruptedError()))
        with path('/var/lib/unifef-deployment/.instagram-test.lock').open('a') as lock:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            maintenance = Maintenance(pathlib.Path(__file__).resolve().parent, *sys.argv[1:])
            maintenance.apply()
    except BaseException:
        stage = maintenance.stage if maintenance else 'preflight'
        print('Manutencao do banco nao confirmada. Etapa: ' + stage + '. Nenhum registro foi apagado.', file=sys.stderr)
        raise SystemExit(1)
