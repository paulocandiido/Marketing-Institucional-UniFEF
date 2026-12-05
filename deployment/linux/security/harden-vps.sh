#!/usr/bin/env bash
# Three phases: add a public key, apply guarded settings, confirm from a NEW key-only connection.
set -Eeuo pipefail
umask 077
fail(){ printf 'Seguranca interrompida: %s\n' "$*" >&2; exit 1; }
[[ $# -ge 3 && $1 =~ ^(authorize|apply|confirm)$ && $2 =~ ^[a-f0-9]{32}$ && $3 =~ ^SHA256:[A-Za-z0-9+/]{43}$ ]] || fail 'argumentos invalidos.'
mode=$1;request=$2;fingerprint=$3
[[ $(id -u) == 0 && $(hostname -s) == vps73354 && -n ${SSH_CONNECTION:-} ]] || fail 'use a VPS e a conexao SSH conferidas.'
kit=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
state=/var/lib/unifef-deployment/security-$request
dropin=/etc/ssh/sshd_config.d/00-unifef-key-only.conf
jail=/etc/fail2ban/jail.d/unifef-sshd.local
origin=https://vps73354.publiccloud.com.br
[[ ! -L $state && ! -L $dropin && ! -L $jail && ! -L /etc/caddy/Caddyfile ]] || fail 'caminho simbolico recusado.'
[[ $(ssh-keygen -lf "$kit/admin.pub" -E sha256 | awk '{print $2}') == "$fingerprint" ]] || fail 'chave publica divergente.'
python3 - "$kit/admin.pub" <<'PY'
import base64,pathlib,sys
p=pathlib.Path(sys.argv[1]);assert p.stat().st_size<=4096
parts=p.read_text().strip().split();assert len(parts) in (2,3) and parts[0]=='ssh-ed25519'
raw=base64.b64decode(parts[1],validate=True);assert len(raw)==51 and raw[4:15]==b'ssh-ed25519'
PY
if [[ $mode == authorize ]]; then
    [[ ! -L /root/.ssh && ! -L /root/.ssh/authorized_keys ]] || fail 'diretorio SSH inesperado.'
    install -d -m 0700 /root/.ssh
    touch /root/.ssh/authorized_keys;chmod 0600 /root/.ssh/authorized_keys
    public=$(head -n1 "$kit/admin.pub")
    grep -qxF -- "$public" /root/.ssh/authorized_keys || printf '\n%s\n' "$public" >> /root/.ssh/authorized_keys
    printf 'UNIFEF_ADMIN_PUBLIC_KEY_INSTALLED_OK\n';exit 0
fi
if [[ $mode == confirm ]]; then
    [[ -f $state/applied && ! -L $state/applied ]] || fail 'aplicacao da configuracao nao conferida.'
    exec 9>"$state/confirmation.lock"
    flock -w 10 9 || fail 'retorno automatico em andamento; conferir o estado.'
    /usr/sbin/sshd -t
    effective=$(/usr/sbin/sshd -T)
    grep -qx 'passwordauthentication no' <<< "$effective"
    grep -Eq '^permitrootlogin (prohibit-password|without-password)$' <<< "$effective"
    systemctl is-active --quiet unifef-comunica postgresql@17-main caddy ssh fail2ban
    curl --silent --fail --connect-timeout 5 --max-time 15 "$origin/api/runtime" > /dev/null
    [[ $(curl --silent --connect-timeout 5 --max-time 10 -o /dev/null -w '%{http_code}' "$origin/api/users") == 401 ]]
    date -u +%FT%TZ > "$state/confirmed"
    systemctl stop "unifef-security-rollback-$request.timer"
    systemctl stop "unifef-security-rollback-$request.service" 2>/dev/null || true
    printf 'UNIFEF_VPS_SECURITY_CONFIRMED_OK\n'
    [[ ! -e /var/run/reboot-required ]] || printf 'UNIFEF_REBOOT_REQUIRED\n'
    exit 0
fi
[[ $# == 7 && $4 =~ ^[a-f0-9]{32}$ && $5 =~ ^[a-f0-9]{64}$ && $6 =~ ^[a-f0-9]{64}$ && $7 =~ ^(upgrade|keep)$ ]] || fail 'comprovantes invalidos.'
backup=$4;backup_hash=$5;jar_hash=$6;packages=$7
[[ ! -e $state ]] || fail 'operacao ja iniciada; conferir estado antes de repetir.'
exec 8>/var/lib/unifef-deployment/.instagram-test.lock
flock -n 8 || fail 'outra manutencao em andamento.'
[[ -f /var/lib/unifef-deployment/preview.completed ]] || fail 'instalacao inicial nao conferida.'
[[ $(sha256sum /opt/unifef-comunica/mkoperation.jar | cut -d' ' -f1) == "$jar_hash" ]] || fail 'versao da aplicacao divergente.'
systemctl is-active --quiet unifef-comunica postgresql@17-main caddy ssh
psql=(runuser -u postgres -- /usr/lib/postgresql/17/bin/psql -X -qAt -h /var/run/postgresql -p 5432 -v ON_ERROR_STOP=1)
cd /tmp
[[ $("${psql[@]}" -d mkoperation_staging -c "SELECT count(*) FROM publication_destinations WHERE current AND execution_mode='REAL' AND status IN ('SENDING','SCHEDULED')") == 0 ]] || fail 'conclua ou suspenda os envios/agendamentos antes da manutencao.'
python3 - "$backup" "$backup_hash" "$kit" <<'PY'
import datetime,hashlib,json,pathlib,sys
i,h,k=sys.argv[1:];base=pathlib.Path('/var/backups/unifef-comunica');r=json.loads((base/('unifef-preview-'+i+'.json')).read_text())
assert r['backupId']==i and r['sha256']==h and r['cryptoRoundTripVerified'] is True and r['isolatedRestoreVerified'] is True and r['liveDatabaseReplaced'] is False
assert r['fileName']=='unifef-preview-'+i+'.ufbackup'
age=(datetime.datetime.now(datetime.timezone.utc)-datetime.datetime.fromisoformat(r['createdAt'])).total_seconds();assert 0<=age<=7200,'backup recente necessario'
digest=hashlib.sha256()
with (base/r['fileName']).open('rb') as f:
 for part in iter(lambda:f.read(1048576),b''):digest.update(part)
assert digest.hexdigest()==h
def tokens(p):return ' '.join(line.split('#',1)[0] for line in p.read_text().splitlines()).split()
current=tokens(pathlib.Path('/etc/caddy/Caddyfile'));root=pathlib.Path(k)
assert current in (tokens(root/'Caddyfile.previous'),tokens(root/'Caddyfile')),'Caddyfile personalizado: revisar antes de substituir'
PY
# Package maintenance happens while password AND the tested key are still available.
if [[ $packages == upgrade ]]; then
    apt-get -o DPkg::Lock::Timeout=60 update
    DEBIAN_FRONTEND=noninteractive NEEDRESTART_MODE=l apt-get -o DPkg::Lock::Timeout=60 -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold --yes --with-new-pkgs upgrade
fi
DEBIAN_FRONTEND=noninteractive NEEDRESTART_MODE=l apt-get -o DPkg::Lock::Timeout=60 --yes --no-install-recommends install fail2ban
install -d -m 0700 "$state"
install -m 0700 "$kit/harden-vps.sh" "$state/harden-vps.sh"
cp -p /etc/caddy/Caddyfile "$state/Caddyfile.before"
if [[ -e $dropin ]];then cp -p "$dropin" "$state/ssh.before";fi
if [[ -e $jail ]];then cp -p "$jail" "$state/jail.before";fi
cat > "$state/rollback.sh" <<EOF
#!/usr/bin/env bash
set -eu
exec 9>'$state/confirmation.lock'
flock -w 15 9
[[ ! -f '$state/confirmed' ]] || exit 0
cp -p '$state/Caddyfile.before' /etc/caddy/Caddyfile
if [[ -f '$state/ssh.before' ]];then cp -p '$state/ssh.before' '$dropin';else rm -f -- '$dropin';fi
if [[ -f '$state/jail.before' ]];then cp -p '$state/jail.before' '$jail';else rm -f -- '$jail';fi
/usr/sbin/sshd -t && systemctl reload ssh
caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile && systemctl reload caddy
systemctl restart fail2ban
EOF
chmod 0700 "$state/rollback.sh"
systemd-run --quiet --unit="unifef-security-rollback-$request" --on-active=5m /bin/bash "$state/rollback.sh"
applied=false
on_exit(){ code=$?;trap - EXIT;if [[ $code != 0 && $applied != true ]];then bash "$state/rollback.sh" || true;fi;exit "$code"; }
trap on_exit EXIT
[[ ! -L /var/log/caddy && ! -L /var/log/caddy/unifef-access.log ]] || fail 'caminho de log simbolico recusado.'
install -d -m 0750 -o caddy -g caddy /var/log/caddy
# Root validation also opens log writers: precreate the file with the service owner.
touch /var/log/caddy/unifef-access.log
chown caddy:caddy /var/log/caddy/unifef-access.log
chmod 0640 /var/log/caddy/unifef-access.log
caddy validate --config "$kit/Caddyfile" --adapter caddyfile
install -m 0644 "$kit/Caddyfile" /etc/caddy/Caddyfile
cat > "$dropin" <<'EOF'
PubkeyAuthentication yes
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin prohibit-password
MaxAuthTries 3
LoginGraceTime 30
MaxStartups 5:30:20
EOF
client=${SSH_CONNECTION%% *}
python3 - "$client" <<'PY'
import ipaddress,sys
ipaddress.ip_address(sys.argv[1])
PY
cat > "$jail" <<EOF
[sshd]
enabled = true
backend = systemd
port = 22
maxretry = 6
findtime = 10m
bantime = 10m
ignoreip = 127.0.0.1/8 ::1 $client
EOF
/usr/sbin/sshd -t
effective=$(/usr/sbin/sshd -T)
grep -qx 'passwordauthentication no' <<< "$effective"
grep -Eq '^permitrootlogin (prohibit-password|without-password)$' <<< "$effective"
systemctl reload caddy
systemctl reload ssh
systemctl enable --now fail2ban
systemctl restart fail2ban
fail2ban-client -t
systemctl is-active --quiet unifef-comunica postgresql@17-main caddy ssh fail2ban
curl --silent --fail --connect-timeout 5 --max-time 15 "$origin/api/runtime" > /dev/null
date -u +%FT%TZ > "$state/applied"
applied=true
printf 'UNIFEF_VPS_SECURITY_AWAITING_NEW_KEY_CONNECTION\n'
