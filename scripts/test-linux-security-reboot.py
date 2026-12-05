"""Test reboot decisions with commands and paths replaced; never reboot any machine."""
import os, pathlib, subprocess, tempfile

project = pathlib.Path(__file__).resolve().parents[1]
fixture = pathlib.Path(tempfile.mkdtemp(prefix='security-reboot-test-', dir=project / '.local'))
original = (project / 'deployment/linux/security/reboot-vps.sh').read_text()
request = '1' * 32
cases = 0
for scenario in ('no-reboot', 'jobs', 'stop-race', 'queue-error', 'queued', 'same-boot', 'changed-boot'):
    root = fixture / scenario
    for directory in ('bin', 'tmp', 'var/lib/unifef-deployment/security-' + request, 'var/run', 'proc/sys/kernel/random'):
        (root / directory).mkdir(parents=True, exist_ok=True)
    state = root / ('var/lib/unifef-deployment/security-' + request)
    (state / 'confirmed').touch()
    (root / 'proc/sys/kernel/random/boot_id').write_text('new-boot' if scenario == 'changed-boot' else 'old-boot')
    if scenario != 'no-reboot':
        (root / 'var/run/reboot-required').touch()
    if scenario in ('same-boot', 'changed-boot'):
        (state / 'boot.before').write_text('old-boot')
    script = original
    for prefix in ('/var', '/proc', '/tmp'):
        script = script.replace(prefix, str(root) + prefix)
    script = script.replace('/usr/lib/postgresql/17/bin/psql', str(root / 'bin/psql'))
    path = root / 'reboot.sh'; path.write_text(script)
    commands = {
        'id': 'echo 0', 'hostname': 'echo vps73354',
        'systemctl': 'echo "$*" >> "$FAKE_ROOT/events"; exit 0',
        'systemd-run': 'echo queue >> "$FAKE_ROOT/events"; [[ $SCENARIO != queue-error ]]',
        'runuser': 'while [[ $1 != -- ]]; do shift; done; shift; exec "$@"',
        'psql': 'if [[ "$*" == *SHOW* ]];then echo 127.0.0.1;elif [[ $SCENARIO == jobs ]];then echo 1;elif [[ $SCENARIO == stop-race && -f "$FAKE_ROOT/queried" ]];then echo 1;else touch "$FAKE_ROOT/queried";echo 0;fi',
        'curl': 'echo "{}"',
    }
    for name, body in commands.items():
        command = root / 'bin' / name
        command.write_text('#!/usr/bin/env bash\nset -eu\n' + body + '\n'); command.chmod(0o700)
    env = dict(os.environ, PATH=str(root / 'bin') + ':' + os.environ['PATH'], FAKE_ROOT=str(root),
               SCENARIO=scenario, SSH_CONNECTION='192.0.2.1 1234 192.0.2.2 22')
    mode = 'check' if scenario in ('same-boot', 'changed-boot') else 'queue'
    result = subprocess.run(['bash', str(path), mode, request], env=env, capture_output=True, text=True, timeout=10)
    events = (root / 'events').read_text() if (root / 'events').exists() else ''
    if scenario == 'no-reboot':
        assert result.returncode == 0 and 'NO_REBOOT_NEEDED' in result.stdout and not events
    elif scenario == 'jobs':
        assert result.returncode != 0 and 'stop unifef-comunica' not in events and 'queue' not in events
    elif scenario in ('stop-race', 'queue-error'):
        assert result.returncode != 0 and 'stop unifef-comunica' in events and 'start unifef-comunica' in events
    elif scenario == 'queued':
        assert result.returncode == 0 and 'REBOOT_QUEUED_OK' in result.stdout and 'queue' in events
        repeated = subprocess.run(['bash', str(path), mode, request], env=env, capture_output=True, text=True, timeout=10)
        assert repeated.returncode != 0 and (root / 'events').read_text().count('queue') == 1
    elif scenario == 'same-boot':
        assert result.returncode != 0 and not (state / 'reboot.checked').exists()
    else:
        assert result.returncode == 0 and 'REBOOT_CHECKED_OK' in result.stdout and (state / 'reboot.checked').exists()
    cases += 1
print('LINUX_SECURITY_REBOOT_TESTS_OK:', cases)
