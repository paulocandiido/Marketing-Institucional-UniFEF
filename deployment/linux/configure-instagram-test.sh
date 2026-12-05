#!/usr/bin/env bash
# Two phases: prepare private configuration + recoverable backup, then activate.
set -Eeuo pipefail
umask 077
export LC_ALL=C.UTF-8
stage=preflight
trap 'code=$?; printf "Configuracao interrompida na etapa %s (codigo %s). Nenhuma senha foi exibida.\n" "$stage" "$code" >&2' ERR
fail() { printf 'Integracao interrompida: %s\n' "$*" >&2; exit 1; }
[[ $# -ge 2 && $# -le 3 && ( $1 == prepare || $1 == activate ) && $2 =~ ^[0-9a-f]{32}$ ]] || fail 'fase ou identificador invalido.'
[[ $(id -u) == 0 && $(hostname -s) == vps73354 && -n ${SSH_CONNECTION:-} ]] || fail 'use a conexao root conferida desta VPS.'
mode=$1
request=$2
kit=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
cd -- "$kit"
sha256sum --quiet -c SHA256SUMS
config=/etc/unifef-comunica
credentials=$config/credentials
app=/opt/unifef-comunica
state=/var/lib/unifef-deployment/instagram-test-$request
dropin=/etc/systemd/system/unifef-comunica.service.d/instagram-test.conf
origin=https://vps73354.publiccloud.com.br
psql=(runuser -u postgres -- /usr/lib/postgresql/17/bin/psql -X -qAt -h /var/run/postgresql -p 5432 -v ON_ERROR_STOP=1)
[[ -f /var/lib/unifef-deployment/preview.completed && ! -L $app/mkoperation.jar && ! -L $config/runtime.env ]] || fail 'implantacao inicial nao conferida.'
[[ ! -L $state && ! -L $credentials && ! -L $dropin ]] || fail 'caminho simbolico recusado.'
db_user=$(sed -n 's/^MKOP_DB_USERNAME=//p' "$config/runtime.env")
[[ $db_user == unifef_preview || $db_user == unifef_runtime ]] || fail 'papel PostgreSQL inesperado.'
exec 8> /var/lib/unifef-deployment/.instagram-test.lock
flock -n 8 || fail 'ja existe outra configuracao em andamento.'
systemctl is-active --quiet unifef-comunica
systemctl is-active --quiet postgresql@17-main
[[ ! -e /var/run/reboot-required ]] || fail 'ha reinicio pendente; conferir antes da atualizacao.'

wait_for_mode() {
    local expected=$1 attempt
    for attempt in {1..90}; do
        if curl --connect-timeout 2 --max-time 5 --silent --fail http://127.0.0.1:8080/api/runtime > "$state/runtime-check.json"; then
            if python3 - "$state/runtime-check.json" "$expected" <<'PY'
import json,sys
r=json.load(open(sys.argv[1]))
sys.exit(0 if r.get('localDemo') is False and r.get('needsSetup') is False and r.get('simulationEnabled') is (sys.argv[2]=='preview') and r.get('institutionalApprovalRequired') is False else 1)
PY
            then return 0; fi
        fi
        systemctl is-active --quiet unifef-comunica || return 1
        sleep 2
    done
    return 1
}

# A lost SSH response after success may be retried without restarting or writing.
if [[ $mode == activate && -f $state/completed ]]; then
    [[ $# == 3 && $3 =~ ^[0-9a-f]{64}$ && $(cat "$state/copied-backup.sha256") == "$3" ]] || fail 'comprovante da ativacao anterior divergente.'
    cmp --silent "$config/runtime.env" "$state/activated.env"
    sha256sum --quiet -c "$state/candidate.sha256"
    [[ $(sha256sum "$app/mkoperation.jar" | cut -d' ' -f1) == $(cut -d' ' -f1 "$state/candidate.sha256") ]] || fail 'JAR ativo difere da ativacao.'
    sha256sum --quiet -c "$state/credentials.sha256"
    wait_for_mode live || fail 'modo ativo precisa de diagnostico.'
    printf 'UNIFEF_LINUX_INSTAGRAM_TEST_READY\nAtivacao anterior conferida; nenhum reinicio ou envio executado.\n'
    exit 0
fi
[[ $(sed -n 's/^SPRING_PROFILES_ACTIVE=//p' "$config/runtime.env") == linux-preview ]] || fail 'esta rotina ativa somente a apresentacao ainda em simulacao.'
[[ ! -e $dropin ]] || fail 'ja existe configuracao de integracao; usar diagnostico antes de alterar.'
[[ $("${psql[@]}" -d mkoperation_staging -c "SELECT count(*) FROM instagram_connections") == 0 ]] || fail 'existem conexoes anteriores; nao gerar nem alterar sua chave implicitamente.'
[[ $("${psql[@]}" -d mkoperation_staging -c "SELECT count(*) FROM publication_destinations WHERE execution_mode='REAL'") == 0 ]] || fail 'existem destinos reais anteriores; revisar antes de ativar.'

if [[ $mode == prepare ]]; then
    stage=prepare
    [[ $# == 2 && ! -e $state ]] || fail 'esta preparacao ja foi utilizada.'
    current_hash=$(sha256sum "$app/mkoperation.jar" | cut -d' ' -f1)
    [[ $current_hash == "$(cat /var/lib/unifef-deployment/preview.started)" ]] || fail 'o JAR atual difere da apresentacao conferida.'
    install -d -m 0700 "$state"
    cp -p "$app/mkoperation.jar" "$state/previous.jar"
    cp -p "$config/runtime.env" "$state/previous.env"
    printf '%s\n' "$current_hash" > "$state/previous-jar.sha256"
    sha256sum "$kit/mkoperation.jar" > "$state/candidate.sha256"
    [[ $(grep -cve '^$' "$config/runtime.env") == 6 ]] || fail 'ha configuracao adicional no runtime; preservar antes de atualizar.'
    for line in 'SPRING_PROFILES_ACTIVE=linux-preview' 'MKOP_DB_URL=jdbc:postgresql://127.0.0.1:5432/mkoperation_staging' "MKOP_DB_USERNAME=$db_user" "MKOP_PUBLIC_ORIGIN=$origin" 'MKOP_DB_MIGRATIONS_ENABLED=false' 'MKOP_BOOTSTRAP_ENABLED=false'; do
        [[ $(grep -Fxc "$line" "$config/runtime.env") == 1 ]] || fail 'runtime da apresentacao divergente; preservar antes de atualizar.'
    done
    printf '\nConfiguracao privada do APP DO INSTAGRAM. Nao informe senha de usuario Instagram.\n'
    printf 'Os campos ficam ocultos. ENTER preserva um campo ja salvo nesta VPS.\n'
    read_field() {
        local name=$1 label=$2 value file=$credentials/$1 candidate
        [[ ! -L $file ]] || fail 'arquivo de credencial simbolico recusado.'
        read -r -s -p "$label: " value </dev/tty; printf '\n'
        if [[ -z $value && -f $file ]]; then value=$(< "$file"); fi
        case "$name" in
            MKOP_META_INSTAGRAM_APP_ID) [[ $value =~ ^[0-9]{1,100}$ ]] || fail 'ID do app Instagram invalido.' ;;
            MKOP_META_INSTAGRAM_APP_SECRET) [[ -n $value && ${#value} -le 1024 && ! $value =~ [[:space:][:cntrl:]] ]] || fail 'chave secreta do app invalida.' ;;
            MKOP_META_GRAPH_VERSION) [[ $value =~ ^v[0-9]+\.[0-9]+$ && ${#value} -le 100 ]] || fail 'versao Graph API invalida; use vN.N validada no app.' ;;
        esac
        candidate=$(mktemp "$credentials/.meta-XXXXXXXX")
        printf '%s' "$value" > "$candidate"
        chmod 0600 "$candidate"
        mv -T -- "$candidate" "$file"
        unset value
    }
    read_field MKOP_META_INSTAGRAM_APP_ID 'ID do APP DO INSTAGRAM (na configuracao Instagram Login)'
    read_field MKOP_META_INSTAGRAM_APP_SECRET 'Chave secreta do APP DO INSTAGRAM'
    read_field MKOP_META_GRAPH_VERSION 'Versao Graph API validada no app (vN.N)'
    [[ ! -L $credentials/MKOP_META_TOKEN_KEY ]] || fail 'arquivo de chave simbolico recusado.'
    if [[ ! -f $credentials/MKOP_META_TOKEN_KEY ]]; then
        generated=$(openssl rand -base64 32)
        printf '%s' "$generated" > "$credentials/MKOP_META_TOKEN_KEY"
        unset generated
    fi
    chmod 0600 "$credentials/MKOP_META_TOKEN_KEY"
    # Back up the new recovery material BEFORE activating Meta or publishing.
    stage=protected-backup
    bash "$kit/export-preview-backup.sh" "$request" --include-meta
    sha256sum "$credentials"/MKOP_META_INSTAGRAM_APP_ID "$credentials"/MKOP_META_INSTAGRAM_APP_SECRET "$credentials"/MKOP_META_GRAPH_VERSION "$credentials"/MKOP_META_TOKEN_KEY "$credentials"/MKOP_MFA_ENCRYPTION_KEY > "$state/credentials.sha256"
    date -u +%FT%TZ > "$state/prepared"
    printf '\nUNIFEF_INSTAGRAM_PRIVATE_PREPARED_OK\nO site continua em simulacao. Baixar e conferir o backup antes de ativar.\n'
    exit 0
fi

stage=activate
[[ $# == 3 && $3 =~ ^[0-9a-f]{64}$ && -f $state/prepared && ! -e $state/completed ]] || fail 'preparacao ou comprovante de copia ausente.'
copied_hash=$3
python3 - "$request" "$copied_hash" <<'PY'
import hashlib,json,pathlib,sys
i,h=sys.argv[1:]
base=pathlib.Path('/var/backups/unifef-comunica')
r=json.loads((base/('unifef-preview-'+i+'.json')).read_text())
assert r['backupId']==i and r['sha256']==h and r['cryptoRoundTripVerified'] is True and r['isolatedRestoreVerified'] is True and r['liveDatabaseReplaced'] is False
digest=hashlib.sha256()
with (base/('unifef-preview-'+i+'.ufbackup')).open('rb') as f:
    for b in iter(lambda:f.read(1048576),b''): digest.update(b)
assert digest.hexdigest()==h
PY
[[ $(sha256sum "$app/mkoperation.jar" | cut -d' ' -f1) == "$(cat "$state/previous-jar.sha256")" ]] || fail 'aplicacao alterada depois da preparacao.'
cmp --silent "$config/runtime.env" "$state/previous.env" || fail 'runtime alterado depois da preparacao.'
sha256sum --quiet -c "$state/credentials.sha256"
sha256sum --quiet -c "$state/candidate.sha256"
changed=false
rollback() {
    local result=$?
    trap - EXIT
    set +e
    if [[ $result != 0 && $changed == true ]]; then
        install -m 0644 "$state/previous.jar" "$app/.rollback-$request.jar"
        mv -T -- "$app/.rollback-$request.jar" "$app/mkoperation.jar"
        install -m 0600 "$state/previous.env" "$config/.rollback-$request.env"
        mv -T -- "$config/.rollback-$request.env" "$config/runtime.env"
        rm -f -- "$dropin"
        systemctl daemon-reload
        systemctl restart unifef-comunica
        if wait_for_mode preview; then printf 'Modo anterior restaurado; banco preservado.\n' >&2
        else printf 'Retorno do servico anterior precisa de diagnostico; banco preservado.\n' >&2; fi
    fi
    exit "$result"
}
trap rollback EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP
install -m 0644 "$kit/mkoperation.jar" "$app/.incoming-$request.jar"
changed=true
mv -T -- "$app/.incoming-$request.jar" "$app/mkoperation.jar"
cat > "$config/.incoming-$request.env" <<EOF
SPRING_PROFILES_ACTIVE=linux-instagram-test
MKOP_DB_URL=jdbc:postgresql://127.0.0.1:5432/mkoperation_staging
MKOP_DB_USERNAME=$db_user
MKOP_PUBLIC_ORIGIN=$origin
MKOP_DB_MIGRATIONS_ENABLED=false
MKOP_BOOTSTRAP_ENABLED=false
MKOP_META_ENABLED=true
MKOP_META_REDIRECT_URI=$origin/api/meta/instagram/callback
MKOP_REAL_PUBLISHING_ENABLED=true
MKOP_REAL_ALLOWED_USERNAMES=curso.sistemas,instituicaofef
MKOP_REAL_PUBLIC_BASE_URI=$origin
MKOP_REAL_STORIES_ENABLED=true
MKOP_REAL_CAROUSELS_ENABLED=true
MKOP_REAL_SCHEDULING_ENABLED=true
MKOP_REAL_REELS_ENABLED=true
EOF
mv -T -- "$config/.incoming-$request.env" "$config/runtime.env"
install -d -m 0755 "$(dirname -- "$dropin")"
cat > "$dropin" <<'EOF'
[Service]
LoadCredential=MKOP_META_INSTAGRAM_APP_ID:/etc/unifef-comunica/credentials/MKOP_META_INSTAGRAM_APP_ID
LoadCredential=MKOP_META_INSTAGRAM_APP_SECRET:/etc/unifef-comunica/credentials/MKOP_META_INSTAGRAM_APP_SECRET
LoadCredential=MKOP_META_GRAPH_VERSION:/etc/unifef-comunica/credentials/MKOP_META_GRAPH_VERSION
LoadCredential=MKOP_META_TOKEN_KEY:/etc/unifef-comunica/credentials/MKOP_META_TOKEN_KEY
EOF
systemd-analyze verify /etc/systemd/system/unifef-comunica.service
systemctl daemon-reload
systemctl restart unifef-comunica
wait_for_mode live || fail 'o novo modo nao confirmou inicializacao.'
curl --connect-timeout 5 --max-time 15 --silent --fail "$origin/api/runtime" > "$state/https-check.json"
python3 - "$state/https-check.json" <<'PY'
import json,sys
r=json.load(open(sys.argv[1])); assert r['simulationEnabled'] is False and r['localDemo'] is False and r['needsSetup'] is False
PY
[[ $(curl --connect-timeout 5 --max-time 10 --silent -o /dev/null -w '%{http_code}' "$origin/api/publications") == 401 ]] || fail 'bloqueio anonimo nao confirmado.'
cp -p "$config/runtime.env" "$state/activated.env"
printf '%s\n' "$copied_hash" > "$state/copied-backup.sha256"
date -u +%FT%TZ > "$state/completed"
changed=false
printf '\nUNIFEF_LINUX_INSTAGRAM_TEST_READY\nPerfis permitidos: curso.sistemas e instituicaofef.\nConectar as duas contas por OAuth na Direcao; somente Marketing autorizado executa envios.\nURI Meta: %s/api/meta/instagram/callback\n' "$origin"
