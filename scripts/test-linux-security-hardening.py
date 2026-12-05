"""Execute the hardening state machine in a rewritten, unprivileged fixture; never on /etc or the VPS."""
import base64, datetime, hashlib, json, os, pathlib, shutil, subprocess, tempfile

project = pathlib.Path(__file__).resolve().parents[1]
area = project / '.local'
fixture = pathlib.Path(tempfile.mkdtemp(prefix='security-hardening-test-', dir=area))
original = (project / 'deployment/linux/security/harden-vps.sh').read_text()
fingerprint = 'SHA256:' + 'A' * 43
request, backup = '1' * 32, '2' * 32

def check(case):
    root = fixture / case
    for directory in ('bin', 'root', 'kit', 'tmp', 'etc/caddy', 'etc/ssh/sshd_config.d', 'etc/fail2ban/jail.d', 'var/lib/unifef-deployment', 'var/backups/unifef-comunica', 'opt/unifef-comunica'):
        (root / directory).mkdir(parents=True, exist_ok=True)
    script = original
    for source in ('/root', '/etc', '/var', '/opt', '/tmp'):
        script = script.replace(source, str(root) + source)
    script = script.replace('/usr/sbin/sshd', str(root / 'bin/sshd'))
    script = script.replace('/usr/lib/postgresql/17/bin/psql', str(root / 'bin/psql'))
    (root / 'kit/harden-vps.sh').write_text(script)
    for name in ('Caddyfile', 'Caddyfile.previous'):
        source = project / ('deployment/linux/Caddyfile' if name == 'Caddyfile' else 'deployment/linux/security/Caddyfile.previous')
        shutil.copyfile(source, root / 'kit' / name)
    baseline = (root / 'kit/Caddyfile.previous').read_text()
    (root / 'etc/caddy/Caddyfile').write_text(baseline)
    raw = (11).to_bytes(4, 'big') + b'ssh-ed25519' + (32).to_bytes(4, 'big') + bytes(32)
    (root / 'kit/admin.pub').write_text('ssh-ed25519 ' + base64.b64encode(raw).decode() + ' synthetic\n')
    (root / 'var/lib/unifef-deployment/preview.completed').touch()
    (root / 'opt/unifef-comunica/mkoperation.jar').write_bytes(b'SYNTHETIC JAR')
    archive = root / ('var/backups/unifef-comunica/unifef-preview-' + backup + '.ufbackup')
    archive.write_bytes(b'SYNTHETIC CIPHERTEXT')
    backup_hash = hashlib.sha256(archive.read_bytes()).hexdigest()
    record = dict(backupId=backup, fileName=archive.name, sha256=backup_hash,
                  createdAt=datetime.datetime.now(datetime.timezone.utc).isoformat(), cryptoRoundTripVerified=True,
                  isolatedRestoreVerified=True, liveDatabaseReplaced=False)
    (archive.with_suffix('.json')).write_text(json.dumps(record))
    implementations = {
        'id': 'echo 0', 'hostname': 'echo vps73354',
        'ssh-keygen': 'echo "256 ' + fingerprint + ' synthetic (ED25519)"',
        'systemctl': 'printf "%s\\n" "$*" >> "$FAKE_ROOT/events"; exit 0',
        'systemd-run': 'echo timer >> "$FAKE_ROOT/events"',
        'apt-get': 'echo packages >> "$FAKE_ROOT/events"',
        'chown': '[[ "$*" == "caddy:caddy $FAKE_ROOT/var/log/caddy/unifef-access.log" ]]',
        'fail2ban-client': 'exit 0',
        'runuser': 'while [[ $1 != -- ]];do shift;done;shift;exec "$@"',
        'psql': 'if [[ $SCENARIO == jobs ]];then echo 1;else echo 0;fi',
        'curl': 'if [[ "$*" == *"http_code"* ]];then printf 401;else printf "{}";fi',
        'caddy': 'if [[ $SCENARIO == badconfig && "$*" == *"/kit/Caddyfile"* ]];then exit 1;fi',
        'sshd': 'if [[ "$*" == *-T* ]];then if [[ -f "$FAKE_ROOT/etc/ssh/sshd_config.d/00-unifef-key-only.conf" ]];then printf "passwordauthentication no\\npermitrootlogin without-password\\n";else printf "passwordauthentication yes\\npermitrootlogin yes\\n";fi;fi',
        'install': 'args=();while (( $# ));do case "$1" in -o|-g)shift 2;;*)args+=("$1");shift;;esac;done;/usr/bin/install "${args[@]}"',
    }
    for name, body in implementations.items():
        p = root / 'bin' / name
        p.write_text('#!/usr/bin/env bash\nset -eu\n' + body + '\n');p.chmod(0o700)
    env = dict(os.environ, PATH=str(root / 'bin') + ':' + os.environ['PATH'],
               SSH_CONNECTION='192.0.2.1 54321 192.0.2.2 22', FAKE_ROOT=str(root), SCENARIO=case)
    def invoke(mode, extra=()):
        return subprocess.run(['bash', str(root / 'kit/harden-vps.sh'), mode, request, fingerprint, *extra],
                              env=env, capture_output=True, text=True, timeout=20)
    authorized = invoke('authorize');assert authorized.returncode == 0, authorized.stderr
    jar_hash = hashlib.sha256((root / 'opt/unifef-comunica/mkoperation.jar').read_bytes()).hexdigest()
    checked_hash = '0'*64 if case == 'backup' else backup_hash
    applied = invoke('apply', [backup, checked_hash, jar_hash, 'keep'])
    state = root / ('var/lib/unifef-deployment/security-' + request)
    if case in ('backup', 'jobs', 'badconfig'):
        assert applied.returncode != 0, case
        assert (root / 'etc/caddy/Caddyfile').read_text() == baseline
        assert not (root / 'etc/ssh/sshd_config.d/00-unifef-key-only.conf').exists()
        assert not (state / 'applied').exists()
    else:
        assert applied.returncode == 0, applied.stderr
        assert (state / 'applied').is_file()
        if case == 'confirmed':
            confirmation = invoke('confirm');assert confirmation.returncode == 0, confirmation.stderr
            assert (state / 'confirmed').exists()
        rollback = subprocess.run(['bash', str(state / 'rollback.sh')], env=env, capture_output=True, text=True, timeout=10)
        assert rollback.returncode == 0, rollback.stderr
        if case == 'timeout':
            assert (root / 'etc/caddy/Caddyfile').read_text() == baseline
            assert not (root / 'etc/ssh/sshd_config.d/00-unifef-key-only.conf').exists()
        else:
            assert (root / 'etc/ssh/sshd_config.d/00-unifef-key-only.conf').is_file()
            assert (root / 'etc/caddy/Caddyfile').read_text() != baseline
    # These are synthetic evidence files under .local; no native host directories are touched.

for scenario in ('backup', 'jobs', 'badconfig', 'timeout', 'confirmed'):
    check(scenario)
print('LINUX_SECURITY_STATE_MACHINE_TESTS_OK: 5')
