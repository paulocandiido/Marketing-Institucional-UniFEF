"""Actual PostgreSQL 17 checks in a disposable loopback-only cluster; no VPS or real DB access."""
import ast
import base64
import hashlib
import json
import os
import pathlib
import re
import shutil
import socket
import subprocess
import tempfile
import time
import urllib.request
import urllib.error
import uuid

root = pathlib.Path(__file__).resolve().parents[1]
pg = pathlib.Path(r'C:\Program Files\PostgreSQL\17\bin')
env = {k: v for k, v in os.environ.items() if not k.upper().startswith(('PG', 'MKOP_DB_', 'MKOP_TEST_DB_'))}
folder = pathlib.Path(tempfile.mkdtemp(prefix='unifef-database-security-')).resolve()
data = folder / 'data'
started = False
checks = 0


def run(args, text=None, timeout=30):
    result = subprocess.run([str(a) for a in args], input=text, capture_output=True, text=True, encoding='utf-8',
                            errors='replace', timeout=timeout, env=env, creationflags=subprocess.CREATE_NO_WINDOW)
    if result.returncode:
        raise RuntimeError('Isolated test command failed: ' + pathlib.Path(str(args[0])).name + '\n' + result.stderr[:2000])
    return result.stdout.strip()


try:
    ast.parse((root / 'deployment/linux/security/inspect-database.py').read_text(encoding='utf-8'))
    assert 'PostgreSQL) 17.' in run([pg / 'postgres.exe', '--version'])
    run([pg / 'initdb.exe', '-D', data, '-U', 'postgres', '--auth=trust', '--encoding=UTF8', '--locale=C'])
    with socket.socket() as probe:
        probe.bind(('127.0.0.1', 0))
        port = probe.getsockname()[1]
    process = subprocess.Popen([str(pg / 'pg_ctl.exe'), 'start', '-w', '-D', str(data), '-l', str(folder / 'postgres.log'),
                                '-o', f'-h 127.0.0.1 -p {port} -c fsync=off -c max_connections=15'],
                               stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                               env=env, creationflags=subprocess.CREATE_NO_WINDOW)
    assert process.wait(timeout=45) == 0
    started = True
    client = [pg / 'psql.exe', '-X', '-qAt', '--no-password', '-h', '127.0.0.1', '-p', str(port), '-U', 'postgres', '-v', 'ON_ERROR_STOP=1']
    run(client + ['-d', 'postgres'], 'CREATE ROLE unifef_preview LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION;\nCREATE DATABASE mkoperation_test_security OWNER unifef_preview;')
    client += ['-d', 'mkoperation_test_security']

    def sql(text):
        return run(client, text)

    migrations = sorted((root / 'src/main/resources/db/migration').glob('V*.sql'), key=lambda p: tuple(int(n) for n in re.match(r'V([0-9_]+)__', p.name)[1].split('_')))
    for migration in migrations:
        sql('SET ROLE unifef_preview;\n' + migration.read_text(encoding='utf-8-sig'))
    sql('SET ROLE unifef_preview; CREATE TABLE flyway_schema_history(installed_rank integer PRIMARY KEY,success boolean NOT NULL); INSERT INTO flyway_schema_history VALUES(1,true);')
    user = uuid.uuid4()
    synthetic_hash = '$2a$12$' + 'A' * 53
    sql(f"INSERT INTO app_users(id,name,username,email,password_hash,role,active,created_at,version) VALUES('{user}','Synthetic only','synthetic.user','synthetic@example.invalid','{synthetic_hash}','MANAGEMENT',true,now(),0)")
    query = (root / 'deployment/linux/security/inspect-database.sql').read_text(encoding='utf-8')
    report = json.loads(run(client + ['-v', 'runtime_role=unifef_preview'], query))
    assert report['applicationRole']['canAlterAudit'] is True
    assert report['applicationRole']['canTruncateAudit'] is True
    assert report['counts']['users'] == 1 and report['counts']['auditEvents'] == 0
    assert report['integrity']['auditAppendOnlyTrigger'] is True
    assert report['integrity']['activeManagementAccounts'] == 1
    for name in ('invalidConstraints', 'disabledTriggers', 'failedMigrations', 'nonBcryptPasswords', 'invalidMetaEnvelopes', 'invalidMfaEnvelopes', 'invalidRecoveryTokenHashes', 'invalidInvitationTokenHashes', 'invalidMediaMetadata'):
        assert report['integrity'][name] == 0, name
    for forbidden in (synthetic_hash, 'synthetic@example.invalid', 'Synthetic only', 'synthetic.user', str(user)):
        assert forbidden not in json.dumps(report), 'Private row leaked into diagnostic'
    checks += 1
    # The diagnostic is genuinely read-only, including if a regression introduces a write.
    failed = subprocess.run([str(a) for a in client], input="BEGIN READ ONLY; DELETE FROM app_users; ROLLBACK;", capture_output=True,
                            text=True, env=env, creationflags=subprocess.CREATE_NO_WINDOW)
    assert failed.returncode != 0 and sql('SELECT count(*) FROM app_users') == '1'
    checks += 1
    sql(f"UPDATE app_users SET password_hash='invalid-synthetic-hash' WHERE id='{user}'")
    assert json.loads(run(client + ['-v', 'runtime_role=unifef_preview'], query))['integrity']['nonBcryptPasswords'] == 1
    checks += 1
    sql(f"UPDATE app_users SET password_hash='{synthetic_hash}' WHERE id='{user}'")
    service_password = uuid.uuid4().hex + uuid.uuid4().hex
    sql(f"ALTER ROLE unifef_preview PASSWORD '{service_password}'; CREATE ROLE outsider LOGIN;")
    harden = (root / 'deployment/linux/security/database-runtime-privileges.sql').read_text(encoding='utf-8')
    course, publication, media, audit = [uuid.uuid4() for _ in range(4)]
    media_data = b'synthetic-image-bytes'
    sql(f"""INSERT INTO courses(id,name,active,created_at,version) VALUES('{course}','Synthetic course',true,now(),0);
      INSERT INTO publications(id,title,format,caption,creator_id,origin_role,content_revision,created_at)
      VALUES('{publication}','Synthetic publication','POST','Synthetic caption','{user}','MARKETING',1,now());
      INSERT INTO publication_media(id,publication_id,content_revision,position,content_type,data,digest)
      VALUES('{media}','{publication}',1,0,'image/jpeg',decode('{media_data.hex()}','hex'),'{hashlib.sha256(media_data).hexdigest()}');
      INSERT INTO audit_logs(id,actor_id,action,resource_type,resource_id,details,created_at)
      VALUES('{audit}','{user}','TEST','USER','{user}','Synthetic fixture',now());""")

    def denied(client_args, statement):
        result = subprocess.run([str(a) for a in client_args], input=statement, capture_output=True, text=True,
                                env=env, creationflags=subprocess.CREATE_NO_WINDOW)
        assert result.returncode != 0, 'Privileged operation unexpectedly succeeded'

    # Schema drift and an unexpected pre-existing role must abort without weakening the live owner.
    sql('CREATE TABLE unexpected_schema_fixture(id integer)')
    denied(client, harden)
    assert sql("SELECT rolcanlogin FROM pg_roles WHERE rolname='unifef_preview'") == 't'
    sql('DROP TABLE unexpected_schema_fixture; CREATE ROLE unifef_runtime LOGIN;')
    denied(client, harden)
    sql('DROP ROLE unifef_runtime')
    checks += 2
    # An unexpected explicit grantee causes a rollback even after the runtime role was created.
    sql('GRANT CONNECT ON DATABASE mkoperation_test_security TO outsider')
    denied(client, harden)
    assert sql("SELECT count(*) FROM pg_roles WHERE rolname='unifef_runtime'") == '0'
    assert sql("SELECT rolcanlogin FROM pg_roles WHERE rolname='unifef_preview'") == 't'
    sql('REVOKE CONNECT ON DATABASE mkoperation_test_security FROM outsider')
    checks += 1
    sql(harden)
    sql(harden)  # Repeat is safe and does not change the credential or ownership.
    runtime = list(client)
    runtime[runtime.index('-U') + 1] = 'unifef_runtime'
    assert run(runtime,'SELECT current_schema()')=='public', 'Hibernate must resolve the application schema, not pg_catalog'
    after = json.loads(run(client + ['-v', 'runtime_role=unifef_runtime'], query))
    assert after['counts']['users'] == 1 and after['counts']['media'] == 1 and after['counts']['auditEvents'] == 1
    for flag in ('superuser', 'createRole', 'createDatabase', 'replication', 'bypassRls', 'canCreateSchema', 'canCreateObjects', 'canAlterAudit', 'canTruncateAudit', 'canUpdateAudit', 'canDeleteAudit'):
        assert after['applicationRole'][flag] is False, flag
    assert sql("SELECT NOT rolcanlogin FROM pg_roles WHERE rolname='unifef_preview'") == 't'
    assert run(runtime, f"SELECT encode(data,'hex') FROM publication_media WHERE id='{media}'") == media_data.hex()
    run(runtime, f"UPDATE courses SET name='Updated synthetic' WHERE id='{course}'; INSERT INTO worker_heartbeats(name,last_attempt,failures) VALUES('fixture',now(),0);")
    new_media = uuid.uuid4()
    run(runtime, f"INSERT INTO publication_media(id,publication_id,content_revision,position,content_type,data,digest) VALUES('{new_media}','{publication}',1,1,'image/jpeg',decode('{media_data.hex()}','hex'),'{hashlib.sha256(media_data).hexdigest()}');")
    assert run(runtime, f"SELECT encode(data,'hex') FROM publication_media WHERE id='{new_media}'") == media_data.hex()
    checks += 2
    for statement in ('DROP TABLE courses;', 'CREATE TABLE intrusion(id integer);', 'CREATE SCHEMA intrusion;',
                      'CREATE TEMP TABLE intrusion(id integer);', 'ALTER TABLE audit_logs DISABLE TRIGGER ALL;',
                      'TRUNCATE audit_logs;', 'DELETE FROM audit_logs;', 'UPDATE audit_logs SET details=details;',
                      'DELETE FROM flyway_schema_history;', 'SET ROLE unifef_preview;', 'CREATE ROLE intrusion;'):
        denied(runtime, statement)
        checks += 1
    outsider = list(client)
    outsider[outsider.index('-U') + 1] = 'outsider'
    denied(outsider, 'SELECT * FROM app_users;')
    checks += 1
    # A restored presentation candidate loses ACLs; reapplying the same policy keeps it usable after a swap.
    candidate = 'unifef_reset_' + uuid.uuid4().hex
    sql('CREATE DATABASE ' + candidate + ' OWNER unifef_preview')
    common = ['-h', '127.0.0.1', '-p', str(port), '-U', 'postgres', '--no-password']
    exported = subprocess.run([str(pg / 'pg_dump.exe')] + common + ['-d', 'mkoperation_test_security', '--format=custom', '--schema-only', '--no-owner', '--no-privileges'],
                              capture_output=True, env=env, creationflags=subprocess.CREATE_NO_WINDOW, timeout=30)
    assert exported.returncode == 0
    restored = subprocess.run([str(pg / 'pg_restore.exe')] + common + ['-d', candidate, '--exit-on-error', '--single-transaction', '--no-owner', '--no-privileges', '--role=unifef_preview'],
                              input=exported.stdout, capture_output=True, env=env, creationflags=subprocess.CREATE_NO_WINDOW, timeout=30)
    assert restored.returncode == 0, restored.stderr.decode('utf-8', 'replace')
    clone_client = list(client)
    clone_client[clone_client.index('-d') + 1] = candidate
    run(clone_client, harden)
    assert run(clone_client, "SELECT has_table_privilege('unifef_runtime','publication_media','INSERT')") == 't'
    checks += 1
    # Exercise real SCRAM authentication using the reused verifier, not merely a SET ROLE simulation.
    hba = data / 'pg_hba.conf'
    hba.write_text('host mkoperation_test_security unifef_runtime 127.0.0.1/32 scram-sha-256\nhost all unifef_runtime all reject\n' + hba.read_text(encoding='utf-8'), encoding='utf-8')
    run([pg / 'pg_ctl.exe', 'reload', '-D', data])
    env['PGPASSWORD'] = 'incorrect-synthetic-password'
    denied(runtime, 'SELECT current_user;')
    env['PGPASSWORD'] = service_password
    assert run(runtime, 'SELECT current_user;') == 'unifef_runtime'
    other = list(runtime)
    other[other.index('-d') + 1] = 'postgres'
    denied(other, 'SELECT 1;')
    owner = list(runtime)
    owner[owner.index('-U') + 1] = 'unifef_preview'
    denied(owner, 'SELECT 1;')
    env.pop('PGPASSWORD')
    checks += 4
    # Start the actual application with the restricted role and no explicit schema override.
    with socket.socket() as probe:
        probe.bind(('127.0.0.1',0))
        web_port=probe.getsockname()[1]
    app_env={k:v for k,v in env.items() if not k.upper().startswith(('MKOP_','SPRING_')) and k.upper() not in ('JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS')}
    app_env.update(MKOP_DB_URL=f'jdbc:postgresql://127.0.0.1:{port}/mkoperation_test_security',MKOP_DB_USERNAME='unifef_runtime',
                   MKOP_DB_PASSWORD=service_password,MKOP_MFA_ENCRYPTION_KEY=base64.b64encode(os.urandom(32)).decode())
    java=pathlib.Path(r'C:\Program Files\Eclipse Adoptium\jdk-17.0.14.7-hotspot\bin\java.exe')
    with (folder/'application.log').open('wb') as log:
        application=subprocess.Popen([str(java),'-jar',str(root/'target/mkoperation-0.0.1-SNAPSHOT.jar'),
          '--spring.profiles.active=database-storage-test','--server.address=127.0.0.1',f'--server.port={web_port}',
          '--spring.jpa.hibernate.ddl-auto=validate','--spring.flyway.enabled=false','--mkoperation.bootstrap.enabled=false',
          '--mkoperation.meta.enabled=false','--mkoperation.real-publishing.enabled=false','--mkoperation.scheduler.enabled=false',
          '--mkoperation.simulation.enabled=false'],env=app_env,cwd=root,stdout=log,stderr=log,creationflags=subprocess.CREATE_NO_WINDOW)
        try:
            opener=urllib.request.build_opener(urllib.request.ProxyHandler({}))
            deadline=time.monotonic()+90
            while time.monotonic()<deadline:
                if application.poll() is not None:
                    raise RuntimeError('Application did not initialize with restricted role: '+(folder/'application.log').read_text(errors='replace')[-1600:])
                try:
                    with opener.open(f'http://127.0.0.1:{web_port}/api/runtime',timeout=2) as response:
                        live=json.load(response)
                    assert live['needsSetup'] is False
                    break
                except OSError:
                    time.sleep(.5)
            else:
                raise RuntimeError('Restricted-role application startup timed out')
            try:
                opener.open(f'http://127.0.0.1:{web_port}/api/users',timeout=3)
                raise AssertionError('Anonymous access unexpectedly succeeded')
            except urllib.error.HTTPError as failure:
                assert failure.code==401
            checks+=1
        finally:
            application.terminate()
            try:application.wait(timeout=20)
            except subprocess.TimeoutExpired:
                application.kill();application.wait(timeout=10)
    print(f'UNIFEF_DATABASE_SECURITY_TESTS_OK ({checks} checks, PostgreSQL 17 isolated)')
finally:
    safe = not started
    if started:
        safe = run([pg / 'pg_ctl.exe', 'stop', '-w', '-m', 'fast', '-D', data]) is not None
    if safe:
        assert folder.parent == pathlib.Path(tempfile.gettempdir()).resolve() and folder.name.startswith('unifef-database-security-')
        shutil.rmtree(folder)
