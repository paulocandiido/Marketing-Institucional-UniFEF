"""Run the actual catalog shell in rewritten fixtures; never access the VPS or host services."""
import hashlib
import json
import os
import pathlib
import subprocess
import tempfile

project = pathlib.Path(__file__).resolve().parents[1]
fixture = pathlib.Path(tempfile.mkdtemp(prefix='course-catalog-shell-test-', dir=project / '.local'))
original = (project / 'deployment/linux/register-unifef-courses.sh').read_text(encoding='utf-8')
request = '1' * 32
cases = ('valid', 'host', 'config', 'jar', 'database', 'sql-failure', 'invalid-result')

for case in cases:
    root = fixture / case
    for directory in ('bin', 'kit', 'etc/unifef-comunica', 'opt/unifef-comunica', 'var/lib/unifef-deployment'):
        (root / directory).mkdir(parents=True, exist_ok=True)
    jar = root / 'opt/unifef-comunica/mkoperation.jar'
    jar.write_bytes(b'SYNTHETIC APPLICATION')
    jar_hash = hashlib.sha256(jar.read_bytes()).hexdigest()
    state = root / 'var/lib/unifef-deployment'
    (state / 'preview.completed').touch()
    database = 'incorrect' if case == 'config' else 'mkoperation_staging'
    (root / 'etc/unifef-comunica/runtime.env').write_text(
        'MKOP_DB_URL=jdbc:postgresql://127.0.0.1:5432/' + database + '\n'
        'MKOP_BOOTSTRAP_ENABLED=false\nSPRING_PROFILES_ACTIVE=linux-instagram-test\n', encoding='utf-8')
    script = original.replace('/usr/lib/postgresql/17/bin', str(root / 'bin'))
    for prefix in ('/etc', '/opt', '/var'):
        script = script.replace(prefix, str(root) + prefix)
    shell = root / 'kit/register-unifef-courses.sh'
    shell.write_text(script, encoding='utf-8')
    sql = root / 'kit/register-unifef-courses.sql'
    sql.write_text('PRIVATE_SQL_STDIN_ONLY\n', encoding='utf-8')
    (root / 'kit/SHA256SUMS').write_text(''.join(
        hashlib.sha256(path.read_bytes()).hexdigest() + '  ' + path.name + '\n' for path in (shell, sql)), encoding='utf-8')
    commands = {
        'id': 'echo 0',
        'hostname': 'if [[ $SCENARIO == host ]];then echo different;else echo vps73354;fi',
        'systemctl': 'printf "%s\\n" "$*" >> "$FAKE_ROOT/services"; [[ $1 == is-active ]]',
        'runuser': 'while [[ $1 != -- ]];do shift;done;shift;exec "$@"',
        'psql': '''
for arg in "$@";do [[ $arg != -f && $arg != --file* ]];done
if [[ "$*" == *"-d postgres"* ]];then
  if [[ $SCENARIO == database ]];then echo 0;else echo 1;fi
else
  [[ "$*" == *"-v actor_username=paulo.candido"* ]]
  [[ $(cat) == PRIVATE_SQL_STDIN_ONLY ]]
  echo sql >> "$FAKE_ROOT/events"
  [[ $SCENARIO != sql-failure ]] || exit 72
  if [[ $SCENARIO == invalid-result ]];then echo '{"requested":32,"created":true,"existing":31,"inactiveExisting":0}'
  else echo '{"requested":32,"created":32,"existing":0,"inactiveExisting":0}';fi
fi''',
    }
    for name, body in commands.items():
        command = root / 'bin' / name
        command.write_text('#!/usr/bin/env bash\nset -eu\n' + body + '\n', encoding='utf-8')
        command.chmod(0o700)
    environment = dict(os.environ, PATH=str(root / 'bin') + ':' + os.environ['PATH'],
                       SCENARIO=case, FAKE_ROOT=str(root), SSH_CONNECTION='192.0.2.1 1234 192.0.2.2 22')
    result = subprocess.run(['bash', str(shell), request, '0' * 64 if case == 'jar' else jar_hash],
                            env=environment, text=True, capture_output=True, timeout=10)
    receipt_path = state / ('course-catalog-' + request + '.json')
    if case == 'valid':
        assert result.returncode == 0, result.stderr
        receipt = json.loads(result.stdout)
        assert receipt['created'] == 32 and receipt['requested'] == 32
        assert receipt['applicationUnchanged'] is True and receipt['requestId'] == request
        assert json.loads(receipt_path.read_text()) == receipt
    else:
        assert result.returncode != 0 and not receipt_path.exists(), (case, result.stdout, result.stderr)
        if case not in ('sql-failure', 'invalid-result'):
            assert not (root / 'events').exists(), case
    if (root / 'services').exists():
        assert all(line.startswith('is-active --quiet ') for line in (root / 'services').read_text().splitlines())
    assert hashlib.sha256(jar.read_bytes()).hexdigest() == jar_hash

print('LINUX_COURSE_CATALOG_SHELL_TESTS_OK:', len(cases))
