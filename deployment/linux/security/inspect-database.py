"""Bounded read-only inventory. Never selects credentials, user identities or media bodies."""
import datetime
import hashlib
import json
import os
import pathlib
import re
import socket
import stat
import subprocess
import sys


def command(args, *, data=None, timeout=30):
    result = subprocess.run(args, input=data, capture_output=True, timeout=timeout, check=False, cwd='/')
    if result.returncode:
        raise RuntimeError('Consulta de leitura indisponivel; nenhum dado foi alterado.')
    return result.stdout.decode('utf-8', 'strict').strip()


def inventory(sql):
    if os.geteuid() != 0 or socket.gethostname().split('.')[0] != 'vps73354':
        raise RuntimeError('VPS inesperada.')
    config = pathlib.Path('/etc/unifef-comunica/runtime.env')
    if config.is_symlink() or not config.is_file():
        raise RuntimeError('Configuracao privada inesperada.')
    # Only select these non-secret keys. Do not return the environment file.
    wanted = {'MKOP_DB_URL', 'MKOP_DB_USERNAME', 'MKOP_DB_MIGRATIONS_ENABLED', 'MKOP_BOOTSTRAP_ENABLED'}
    settings = {}
    for line in config.read_text().splitlines():
        name, _, value = line.partition('=')
        if name in wanted:
            if name in settings:
                raise RuntimeError('Configuracao duplicada.')
            settings[name] = value
    if settings.get('MKOP_DB_URL') != 'jdbc:postgresql://127.0.0.1:5432/mkoperation_staging':
        raise RuntimeError('Identidade do banco divergente.')
    role = settings.get('MKOP_DB_USERNAME', '')
    if role not in ('unifef_preview', 'unifef_runtime'):
        raise RuntimeError('Papel da aplicacao inesperado; requer conferencia.')
    pg = ['runuser', '-u', 'postgres', '--', '/usr/lib/postgresql/17/bin/psql', '-X', '-qAt', '--no-password',
          '-h', '/var/run/postgresql', '-p', '5432', '-d', 'mkoperation_staging', '-v', 'ON_ERROR_STOP=1', '-v', 'runtime_role=' + role]
    report = json.loads(command(pg, data=sql.encode('utf-8'), timeout=90))
    report.update(schemaVersion=1, checkedAtUtc=datetime.datetime.now(datetime.timezone.utc).isoformat(),
                  readOnly=True, runtimeRole=role, migrationAtStartup=settings.get('MKOP_DB_MIGRATIONS_ENABLED', 'false'),
                  bootstrapEnabled=settings.get('MKOP_BOOTSTRAP_ENABLED', 'false'))
    report['listeningTcp'] = command(['ss', '-lnt'])
    report['firewall'] = command(['ufw', 'status', 'verbose'])
    paths = ['/etc/unifef-comunica', '/etc/unifef-comunica/runtime.env', '/etc/unifef-comunica/credentials',
             '/etc/unifef-comunica/credentials/MKOP_DB_PASSWORD', '/etc/unifef-comunica/credentials/MKOP_MFA_ENCRYPTION_KEY',
             '/etc/unifef-comunica/credentials/MKOP_META_TOKEN_KEY', '/var/lib/postgresql/17/main', '/var/backups/unifef-comunica']
    report['privateFileModes'] = []
    for name in paths:
        path = pathlib.Path(name)
        if not path.exists():
            report['privateFileModes'].append(dict(path=name, exists=False))
            continue
        value = path.lstat()
        report['privateFileModes'].append(dict(path=name, exists=True, symlink=stat.S_ISLNK(value.st_mode),
                                               mode=oct(stat.S_IMODE(value.st_mode)), uid=value.st_uid, gid=value.st_gid))
    jar = pathlib.Path('/opt/unifef-comunica/mkoperation.jar')
    with jar.open('rb') as stream:
        report['installedJarSha256'] = hashlib.file_digest(stream, 'sha256').hexdigest()
    report['filesystem'] = command(['df', '-P', '/var/lib/postgresql/17/main', '/var/backups/unifef-comunica'])
    return report


if __name__ == '__main__':
    try:
        source = pathlib.Path(__file__).with_suffix('.sql')
        if source.is_symlink() or source.stat().st_size > 200000:
            raise RuntimeError('Consulta inesperada.')
        sql = source.read_text(encoding='utf-8')
        if not sql.startswith('BEGIN READ ONLY;') or not sql.rstrip().endswith('ROLLBACK;'):
            raise RuntimeError('Consulta inesperada.')
        report = inventory(sql)
        print(json.dumps(report, ensure_ascii=True, indent=2))
        print('UNIFEF_DATABASE_READ_DIAGNOSTIC_OK')
    except Exception:
        print('Diagnostico do banco nao concluido. Nenhuma correcao foi executada.', file=sys.stderr)
        raise SystemExit(1)
