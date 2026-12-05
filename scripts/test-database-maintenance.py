"""Linux-only state-machine tests. Every filesystem path is redirected; all service/package/DB calls are fake."""
import datetime
import hashlib
import importlib.util
import json
import os
import pathlib
import shutil
import subprocess
import sys
import tempfile

project = pathlib.Path(__file__).resolve().parents[1]
source = project / 'deployment/linux/security/harden-database.py'
sys.dont_write_bytecode = True
spec = importlib.util.spec_from_file_location('database_hardening', source)
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)
recover_spec=importlib.util.spec_from_file_location('database_recovery',project/'deployment/linux/security/recover-database.py')
recovery=importlib.util.module_from_spec(recover_spec)
recover_spec.loader.exec_module(recovery)
recovery.module=module
assert os.geteuid() == 0, 'Run this isolated Linux fixture as root inside WSL; no real service is accessed.'
fixture = pathlib.Path(tempfile.mkdtemp(prefix='unifef-database-maintenance-test-')).resolve()
request, backup = '1' * 32, '2' * 32


class Fake(module.Maintenance):
    def __init__(self, kit, case, archive_hash, jar_hash):
        super().__init__(kit, request, backup, archive_hash, jar_hash)
        self.case, self.calls, self.health_calls, self.pending_calls = case, [], 0, 0
        self.final_role = {'superuser': False, 'createRole': False, 'createDatabase': False, 'replication': False,
                           'bypassRls': False, 'canCreateSchema': False, 'canCreateObjects': False, 'canAlterAudit': False,
                           'canTruncateAudit': False, 'canUpdateAudit': False, 'canDeleteAudit': False}

    def command(self, args, data=None, timeout=30, env=None, allow_failure=False):
        self.calls.append(tuple(args))
        text = data.decode() if data else ''
        output, code = b'', 0
        if args == module.PG:
            if 'SELECT json_build_object(\'listen\'' in text:
                output = json.dumps(dict(listen='127.0.0.1', hba='/etc/postgresql/17/main/pg_hba.conf', version='170011')).encode()
            elif "FROM pg_extension" in text:
                output = b'1' if self.case == 'extension' else b'0'
            elif "'ownerLogin'" in text:
                output = b'{"ownerLogin":true,"runtimeLogin":false}'
            elif 'publication_destinations WHERE current' in text:
                self.pending_calls += 1
                output = b'1' if self.case == 'pending' or self.case == 'race' and self.pending_calls == 2 else b'0'
            elif 'server_version_num' in text:
                output = b'170012'
            elif text == 'SHOW server_version':
                output = b'17.12'
            elif 'SELECT json_build_object(\'users\'' in text:
                output = b'{"users":1,"courses":32,"media":0}'
            elif 'Administrative maintenance only' in text and self.case == 'sql':
                code = 1
            elif 'pg_hba_file_rules' in text:
                output = b'1' if self.case == 'hba' else b'0'
            elif 'pg_reload_conf' in text:
                output = b't'
        elif args[:2] == ['apt-get', 'update'] and self.case == 'packages':
            code = 1
        elif args[:2] == ['apt-cache', 'policy']:
            output = b'  Candidate: 18.7-1\n' if self.case == 'major-version' else b'  Candidate: 17.12-1.pgdg24.04+2\n'
        elif args[0] == '/usr/lib/postgresql/17/bin/psql':
            database = args[args.index('-d') + 1]
            assert env['PGPASSWORD'] == 'synthetic-database-password-123456'
            if database == 'mkoperation_staging':
                code, output = (1, b'') if self.case == 'auth' else (0, b'unifef_runtime')
            else:
                code = 0 if self.case == 'cross-database' else 1
        elif args[0] == 'python3':
            assert self.case != 'before-health', 'Unexpected diagnostic call'
            flags = dict(self.final_role)
            if self.case == 'privileges':
                flags['canAlterAudit'] = True
            integrity = dict(auditAppendOnlyTrigger=True, activeManagementAccounts=1, invalidConstraints=0,
                             disabledTriggers=0, failedMigrations=0, nonBcryptPasswords=0, invalidMetaEnvelopes=0,
                             invalidMfaEnvelopes=0, invalidRecoveryTokenHashes=0, invalidInvitationTokenHashes=0, invalidMediaMetadata=0)
            if self.case == 'integrity':
                integrity['nonBcryptPasswords'] = 1
            output = (json.dumps(dict(runtimeRole='unifef_runtime', applicationRole=flags, integrity=integrity)) + '\nUNIFEF_DATABASE_READ_DIAGNOSTIC_OK\n').encode()
        if code and not allow_failure:
            raise RuntimeError('Synthetic failure')
        return subprocess.CompletedProcess(args, code, output, b'')

    def health(self):
        self.health_calls += 1
        if self.case == 'health' and self.health_calls == 1:
            raise RuntimeError('Synthetic unavailable application')


checks = 0
try:
    for case in ('valid', 'pending', 'race', 'extension', 'backup', 'jar', 'packages', 'major-version', 'sql', 'hba', 'auth', 'cross-database', 'health', 'privileges', 'integrity'):
        area = fixture / case
        module.BASE = area
        for directory in ('etc/unifef-comunica/credentials', 'etc/postgresql/17/main', 'var/lib/unifef-deployment', 'opt/unifef-comunica', 'var/backups/unifef-comunica', 'kit'):
            (area / directory).mkdir(parents=True)
        config = area / 'etc/unifef-comunica/runtime.env'
        initial_config = ('MKOP_DB_URL=jdbc:postgresql://127.0.0.1:5432/mkoperation_staging\nMKOP_DB_USERNAME=unifef_preview\n'
                          'MKOP_DB_MIGRATIONS_ENABLED=false\nMKOP_BOOTSTRAP_ENABLED=false\nMKOP_PUBLIC_ORIGIN=https://example.org\n')
        config.write_text(initial_config)
        config.chmod(0o600)
        hba = area / 'etc/postgresql/17/main/pg_hba.conf'
        initial_hba = 'local all postgres peer\nhost all all 127.0.0.1/32 scram-sha-256\n'
        hba.write_text(initial_hba)
        hba.chmod(0o640)
        credential = area / 'etc/unifef-comunica/credentials/MKOP_DB_PASSWORD'
        credential.write_text('synthetic-database-password-123456')
        credential.chmod(0o600)
        (area / 'var/lib/unifef-deployment/preview.completed').touch()
        jar = area / 'opt/unifef-comunica/mkoperation.jar'
        jar.write_bytes(b'SYNTHETIC JAR')
        jar_hash = hashlib.sha256(jar.read_bytes()).hexdigest()
        archive = area / ('var/backups/unifef-comunica/unifef-preview-' + backup + '.ufbackup')
        archive.write_bytes(b'SYNTHETIC ENCRYPTED BACKUP')
        archive_hash = hashlib.sha256(archive.read_bytes()).hexdigest()
        receipt = dict(backupId=backup, sha256=archive_hash, databaseName='mkoperation_staging', cryptoRoundTripVerified=True,
                       isolatedRestoreVerified=True, liveDatabaseReplaced=False, createdAt=datetime.datetime.now(datetime.timezone.utc).isoformat())
        if case == 'backup':
            receipt['isolatedRestoreVerified'] = 'true'
        archive.with_suffix('.json').write_text(json.dumps(receipt))
        (area / 'kit/database-runtime-privileges.sql').write_text((project / 'deployment/linux/security/database-runtime-privileges.sql').read_text())
        operation = Fake(area / 'kit', case, archive_hash, '0' * 64 if case == 'jar' else jar_hash)
        # Retry delays are unnecessary for synthetic, deterministic failures.
        module.time.sleep = lambda *_: None
        failed = False
        error = None
        try:
            operation.apply()
        except Exception as failure:
            failed = True
            error = failure
        if case == 'valid':
            assert not failed and (operation.state / 'completed.json').is_file(), str(error)
            assert 'MKOP_DB_USERNAME=unifef_runtime' in config.read_text()
            assert hba.read_text().startswith(module.HBA_BLOCK)
            assert module.with_hba_block(hba.read_text()) == hba.read_text()
        else:
            assert failed and not (operation.state / 'completed.json').exists(), case
            assert config.read_text() == initial_config and hba.read_text() == initial_hba, case
            if case in ('pending', 'extension', 'backup', 'jar'):
                assert not any(call[:2] in (('systemctl', 'stop'), ('apt-get', 'update')) for call in operation.calls), case
            else:
                assert ('systemctl', 'start', 'unifef-comunica') in operation.calls, case
        assert config.stat().st_mode & 0o777 == 0o600
        assert hba.stat().st_mode & 0o777 == 0o640
        assert credential.read_text() == 'synthetic-database-password-123456'
        assert jar.read_bytes() == b'SYNTHETIC JAR'
        checks += 1
        if case=='health':
            original_factory=module.Maintenance
            module.Maintenance=lambda *_:operation
            try:
                recovery.recover(request,backup,archive_hash,jar_hash)
                assert (operation.state/'service-recovered.json').is_file()
                assert config.read_text()==initial_config and hba.read_text()==initial_hba
                checks+=1
            finally:
                module.Maintenance=original_factory
    try:
        module.with_hba_block('# BEGIN UNIFEF DATABASE RUNTIME V1\nmalformed\n')
        raise AssertionError('Malformed managed block accepted')
    except RuntimeError:
        checks += 1
    print(f'UNIFEF_DATABASE_MAINTENANCE_TESTS_OK ({checks} isolated cases)')
finally:
    assert fixture.parent == pathlib.Path(tempfile.gettempdir()).resolve() and fixture.name.startswith('unifef-database-maintenance-test-')
    shutil.rmtree(fixture)
