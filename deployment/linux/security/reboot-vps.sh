#!/usr/bin/env bash
set -Eeuo pipefail
umask 077
[[ $# == 2 && $1 =~ ^(queue|check)$ && $2 =~ ^[a-f0-9]{32}$ && $(id -u) == 0 && $(hostname -s) == vps73354 && -n ${SSH_CONNECTION:-} ]] || exit 1
state=/var/lib/unifef-deployment/security-$2
[[ -f $state/confirmed && ! -L $state ]] || exit 1
if [[ $1 == check ]]; then
    [[ -f $state/boot.before && $(cat /proc/sys/kernel/random/boot_id) != "$(cat "$state/boot.before")" ]] || exit 1
    systemctl is-active --quiet unifef-comunica postgresql@17-main caddy ssh fail2ban
    [[ $(runuser -u postgres -- /usr/lib/postgresql/17/bin/psql -X -qAt -h /var/run/postgresql -d mkoperation_staging -c 'SHOW listen_addresses') == 127.0.0.1 ]]
    curl --silent --fail --connect-timeout 5 --max-time 10 https://vps73354.publiccloud.com.br/api/runtime > /dev/null
    date -u +%FT%TZ > "$state/reboot.checked"
    printf 'UNIFEF_SECURITY_REBOOT_CHECKED_OK\n';exit 0
fi
if [[ ! -e /var/run/reboot-required ]];then printf 'UNIFEF_SECURITY_NO_REBOOT_NEEDED\n';exit 0;fi
[[ ! -f $state/boot.before ]] || { printf 'Reinicio ja solicitado; confira o estado antes de repetir.\n' >&2;exit 1; }
for service in unifef-comunica postgresql caddy;do systemctl is-enabled --quiet "$service";done
systemctl is-enabled --quiet ssh || systemctl is-enabled --quiet ssh.socket
exec 8>/var/lib/unifef-deployment/.instagram-test.lock
flock -n 8
cd /tmp
pending(){ runuser -u postgres -- /usr/lib/postgresql/17/bin/psql -X -qAt -h /var/run/postgresql -d mkoperation_staging -v ON_ERROR_STOP=1 -c "SELECT count(*) FROM publication_destinations WHERE current AND execution_mode='REAL' AND status IN ('SENDING','SCHEDULED')"; }
[[ $(pending) == 0 ]] || { printf 'Ha envios/agendamentos pendentes; reinicio nao solicitado.\n' >&2;exit 1; }
stopped=false
recover(){ code=$?;trap - EXIT;if [[ $code != 0 && $stopped == true ]];then systemctl start unifef-comunica;fi;exit "$code"; }
trap recover EXIT
systemctl stop unifef-comunica;stopped=true
[[ $(pending) == 0 ]] || exit 1
cat /proc/sys/kernel/random/boot_id > "$state/boot.before"
systemd-run --quiet --unit="unifef-security-reboot-$2" --on-active=10s /bin/bash -c 'systemctl reboot || systemctl start unifef-comunica'
stopped=false
printf 'UNIFEF_SECURITY_REBOOT_QUEUED_OK\n'
