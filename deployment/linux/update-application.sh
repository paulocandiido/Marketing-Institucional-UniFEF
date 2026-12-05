#!/usr/bin/env bash
# Code/assets and the two approved upload ceilings. No schema/private configuration changes.
set -Eeuo pipefail
umask 077
fail(){ printf 'Atualizacao interrompida: %s\n' "$*" >&2; exit 1; }
[[ $# == 5 && $1 =~ ^[a-f0-9]{32}$ && $2 =~ ^[a-f0-9]{64}$ && $3 =~ ^[a-f0-9]{64}$ && $4 =~ ^[a-f0-9]{32}$ && $5 =~ ^[a-f0-9]{64}$ ]] || fail 'argumentos invalidos.'
[[ $(id -u) == 0 && $(hostname -s) == vps73354 && -n ${SSH_CONNECTION:-} ]] || fail 'use a conexao root conferida.'
request=$1;previous_hash=$2;next_hash=$3;backup_id=$4;backup_hash=$5
kit=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
cd -- "$kit"
sha256sum --quiet -c SHA256SUMS
app=/opt/unifef-comunica
config=/etc/unifef-comunica/runtime.env
state=/var/lib/unifef-deployment/update-$request
origin=https://vps73354.publiccloud.com.br
[[ ! -L $app/mkoperation.jar && ! -L $config && ! -L $state ]] || fail 'caminho simbolico recusado.'
[[ -f /var/lib/unifef-deployment/preview.completed ]] || fail 'instalacao inicial nao conferida.'
[[ $(sed -n 's/^SPRING_PROFILES_ACTIVE=//p' "$config") == linux-instagram-test ]] || fail 'perfil atual inesperado.'
exec 8> /var/lib/unifef-deployment/.instagram-test.lock
flock -n 8 || fail 'outra manutencao esta em andamento.'
[[ $(sha256sum "$kit/mkoperation.jar" | cut -d' ' -f1) == "$next_hash" ]] || fail 'pacote diferente do conferido.'
wait_for_application(){
    local attempt
    for attempt in {1..90}; do
        if curl --silent --fail --connect-timeout 2 --max-time 5 http://127.0.0.1:8080/api/runtime > "$state/runtime.json"; then
            if python3 - "$state/runtime.json" <<'PY'
import json,sys
r=json.load(open(sys.argv[1]));sys.exit(0 if r.get('simulationEnabled') is False and r.get('localDemo') is False and r.get('needsSetup') is False else 1)
PY
            then return 0; fi
        fi
        systemctl is-active --quiet unifef-comunica || return 1
        sleep 2
    done
    return 1
}
public_check(){
    curl --silent --fail --connect-timeout 5 --max-time 15 "$origin/assets/ui.js" > "$state/ui.js"
    python3 - "$kit/mkoperation.jar" "$state/ui.js" <<'PY'
import hashlib,sys,zipfile
with zipfile.ZipFile(sys.argv[1]) as jar: expected=hashlib.sha256(jar.read('BOOT-INF/classes/static/assets/ui.js')).digest()
assert hashlib.sha256(open(sys.argv[2],'rb').read()).digest()==expected
PY
    [[ $(curl --silent --connect-timeout 5 --max-time 10 -o /dev/null -w '%{http_code}' "$origin/api/publications") == 401 ]] || fail 'bloqueio anonimo nao confirmado.'
}
if [[ -f $state/completed ]]; then
    [[ $(sha256sum "$app/mkoperation.jar" | cut -d' ' -f1) == "$next_hash" ]] || fail 'versao mudou depois da atualizacao.'
    wait_for_application;public_check
    printf 'UNIFEF_APPLICATION_UPDATED_OK\nAtualizacao anterior conferida, sem novo reinicio.\n';exit 0
fi
[[ ! -e $state && $(sha256sum "$app/mkoperation.jar" | cut -d' ' -f1) == "$previous_hash" ]] || fail 'versao atual diferente da esperada; fazer diagnostico antes de repetir.'
systemctl is-active --quiet unifef-comunica
systemctl is-active --quiet postgresql@17-main
psql=(runuser -u postgres -- /usr/lib/postgresql/17/bin/psql -X -qAt -h /var/run/postgresql -p 5432 -v ON_ERROR_STOP=1)
[[ $("${psql[@]}" -d mkoperation_staging -c "SELECT count(*) FROM publication_destinations WHERE current AND execution_mode='REAL' AND status IN ('SENDING','SCHEDULED')") == 0 ]] || fail 'ha envios ou agendamentos reais pendentes; concluir ou suspender antes da manutencao.'
python3 - "$backup_id" "$backup_hash" "$app/mkoperation.jar" "$kit/mkoperation.jar" <<'PY'
import hashlib,json,pathlib,sys,zipfile
i,h,old,new=sys.argv[1:];base=pathlib.Path('/var/backups/unifef-comunica')
r=json.loads((base/('unifef-preview-'+i+'.json')).read_text())
assert r['backupId']==i and r['sha256']==h and r['isolatedRestoreVerified'] is True and r['cryptoRoundTripVerified'] is True and r['liveDatabaseReplaced'] is False
digest=hashlib.sha256()
with (base/('unifef-preview-'+i+'.ufbackup')).open('rb') as f:
    for part in iter(lambda:f.read(1048576),b''):digest.update(part)
assert digest.hexdigest()==h
PY
# Exact, tested comparison: only 50MB/85MB -> 1GB plus multipart overhead is allowed.
# All migrations, security/connection properties and the private runtime.env stay protected.
/usr/lib/jvm/temurin-17-jdk-amd64/bin/java "$kit/ValidateApplicationUpdate.java" "$app/mkoperation.jar" "$kit/mkoperation.jar"
install -d -m 0700 "$state"
cp -p "$app/mkoperation.jar" "$state/previous.jar"
sha256sum "$config" > "$state/config.sha256"
changed=false
service_stopped=false
rollback_update(){
    local status=$?
    trap - EXIT;set +e
    if [[ $status != 0 && $changed == true ]]; then
        install -m 0644 "$state/previous.jar" "$app/.rollback-$request.jar"
        mv -T -- "$app/.rollback-$request.jar" "$app/mkoperation.jar"
    fi
    if [[ $status != 0 && ( $changed == true || $service_stopped == true ) ]]; then
        systemctl restart unifef-comunica
        if wait_for_application;then printf 'Versao anterior restaurada; banco e configuracao preservados.\n' >&2
        else printf 'Servico precisa de diagnostico; banco e configuracao preservados.\n' >&2;fi
    fi
    exit "$status"
}
trap rollback_update EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP
# Recheck after graceful shutdown: a request may have arrived during preflight.
# Never replace code while a publishing worker can start another destination.
service_stopped=true
systemctl stop unifef-comunica
[[ $("${psql[@]}" -d mkoperation_staging -c "SELECT count(*) FROM publication_destinations WHERE current AND execution_mode='REAL' AND status IN ('SENDING','SCHEDULED')") == 0 ]] || fail 'um envio ou agendamento iniciou durante a preparacao; versao anterior sera retomada.'
install -m 0644 "$kit/mkoperation.jar" "$app/.incoming-$request.jar"
changed=true
mv -T -- "$app/.incoming-$request.jar" "$app/mkoperation.jar"
systemctl restart unifef-comunica
wait_for_application || fail 'inicializacao da nova versao nao confirmada.'
sha256sum --quiet -c "$state/config.sha256"
public_check
printf '%s\n' "$next_hash" > "$state/deployed.sha256"
date -u +%FT%TZ > "$state/completed"
changed=false
service_stopped=false
printf 'UNIFEF_APPLICATION_UPDATED_OK\nCodigo e limites de upload atualizados. Usuarios, banco, conexoes e configuracao privada preservados. Nenhuma publicacao solicitada pelo roteiro.\n'
