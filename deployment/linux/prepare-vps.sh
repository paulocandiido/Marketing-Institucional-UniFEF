#!/usr/bin/env bash
# Base packages only. Does not deploy the app, provision logins or publish content.
set -Eeuo pipefail
umask 077
export DEBIAN_FRONTEND=noninteractive
export NEEDRESTART_MODE=l
export LC_ALL=C
stage=preflight
trap 'result=$?; printf "Preparacao falhou na etapa %s, linha %s (codigo %s).\n" "$stage" "$LINENO" "$result" >&2' ERR

fail() { printf 'Preparacao interrompida: %s\n' "$*" >&2; exit 1; }
mode=${1:-prepare}
[[ $# -le 1 && ( $mode == prepare || $mode == --finish ) ]] || fail 'modo de execucao invalido.'
configure_firewall() {
    # An empty ruleset needs a normal first rule. Existing rules need the SSH
    # allowance prepended so an older deny cannot shadow it. Avoid numeric insert.
    local added_rules
    local ssh_rule=(allow 22/tcp comment 'UniFEF SSH')
    added_rules=$(ufw show added)
    if grep -Eq '^ufw (allow|deny|reject|limit|route|insert|prepend)' <<< "$added_rules"; then
        ssh_rule=(prepend "${ssh_rule[@]}")
    fi
    # Validate every planned rule/policy before changing firewall state.
    ufw --dry-run "${ssh_rule[@]}" >/dev/null
    ufw --dry-run default deny incoming >/dev/null
    ufw --dry-run default allow outgoing >/dev/null
    ufw "${ssh_rule[@]}"
    ufw default deny incoming
    ufw default allow outgoing
    ufw --force enable
    local firewall_status
    firewall_status=$(ufw status verbose)
    printf '%s\n' "$firewall_status"
    grep -q '^Status: active$' <<< "$firewall_status" || fail 'UFW nao confirmou estado ativo.'
    grep -Eq '^Default: deny \(incoming\), allow \(outgoing\)' <<< "$firewall_status" || fail 'politicas do firewall nao confirmadas.'
    grep -Eq '^22/tcp[[:space:]]+ALLOW IN[[:space:]]' <<< "$firewall_status" || fail 'permissao de entrada SSH nao confirmada.'
}
write_postgresql_settings() {
    # Write string literals explicitly: pg_conftool may treat an IPv4 address
    # as numeric and emit it without the quotes required by PostgreSQL.
    awk -v listen="listen_addresses = '127.0.0.1'" \
        -v encryption="password_encryption = 'scram-sha-256'" '
        /^[[:space:]]*listen_addresses[[:space:]]*=/ { print listen; listeners++; next }
        /^[[:space:]]*password_encryption[[:space:]]*=/ { print encryption; passwords++; next }
        { print }
        END {
            if (listeners > 1 || passwords > 1) exit 2
            if (!listeners) print listen
            if (!passwords) print encryption
        }
    ' "$1" > "$2"
}
[[ $(id -u) == 0 ]] || fail 'execute como root.'
[[ -r /etc/os-release ]] || fail 'sistema operacional nao identificado.'
. /etc/os-release
[[ $ID == ubuntu && $VERSION_ID == 24.04 && $VERSION_CODENAME == noble ]] || fail 'este roteiro exige Ubuntu 24.04 LTS.'
[[ $(dpkg --print-architecture) == amd64 ]] || fail 'arquitetura diferente da VPS preparada.'
[[ -n ${SSH_CONNECTION:-} ]] || fail 'execute pela sessao SSH conferida.'
read -r client_ip client_port server_ip ssh_port <<< "$SSH_CONNECTION"
[[ $(hostname -s) == vps73354 && $ssh_port == 22 ]] || fail 'hostname ou porta SSH divergente da VPS conferida.'

# Do not repurpose a server that acquired other public services after inspection.
while read -r endpoint; do
    case "$endpoint" in
        127.*|\[::1\]:*|0.0.0.0:22|\[::\]:22|*:22) ;;
        *) fail "ha outro servico TCP exposto em $endpoint; conferir antes de continuar." ;;
    esac
done < <(ss -H -lnt | awk '{print $4}')

state=/var/lib/unifef-deployment
if [[ $mode == --finish ]]; then
    [[ -f $state/prepare.started && ! -L $state/prepare.started ]] || fail 'preparo anterior deste projeto nao encontrado.'
    java_bin=/usr/lib/jvm/temurin-17-jdk-amd64/bin/java
    [[ -x $java_bin && -x /usr/lib/postgresql/17/bin/psql ]] || fail 'Java 17 ou PostgreSQL 17 ausente; nao e possivel apenas finalizar.'
    java_version=$("$java_bin" -version 2>&1)
    printf '%s\n' "$java_version"
    [[ $java_version == *'version "17.'* ]] || fail 'a versao Java instalada nao e 17.'
    /usr/lib/postgresql/17/bin/psql --version
    command -v ffmpeg >/dev/null && command -v ffprobe >/dev/null || fail 'ferramentas de video ausentes.'
else
if [[ ! -e $state/prepare.started ]]; then
    if command -v pg_lsclusters >/dev/null 2>&1 && [[ -n $(pg_lsclusters --no-header) ]]; then
        fail 'existe um cluster PostgreSQL anterior; nao sera alterado implicitamente.'
    fi
    if command -v ufw >/dev/null 2>&1 && ufw show added | grep -Eq '^ufw (allow|deny|reject|limit|route|insert)'; then
        fail 'ha regras UFW anteriores; revisar antes de modificar o firewall.'
    fi
fi
install -d -o root -g root -m 0700 "$state"
touch "$state/prepare.started"
chmod 0600 "$state/prepare.started"

printf 'Instalando ferramentas de repositorio...\n'
stage=repository-tools
apt-get update </dev/null
apt-get install -y --no-install-recommends ca-certificates curl gnupg ufw </dev/null

work=$(mktemp -d /var/tmp/unifef-prerequisites-XXXXXXXX)
cleanup() {
    local result=$?
    rm -f -- "$work/pgdg.asc" "$work/adoptium.asc" "$work/pgdg.sources" "$work/adoptium.sources"
    if [[ -n ${config_temp:-} && $config_temp == /etc/postgresql/17/main/.unifef-config-* ]]; then
        rm -f -- "$config_temp"
    fi
    rmdir -- "$work"
    return "$result"
}
trap cleanup EXIT
install -d -m 0755 /etc/apt/keyrings
stage=repositories

# Only official HTTPS key endpoints; each key is scoped to its own apt source.
curl --proto '=https' --tlsv1.2 --fail --silent --show-error \
    https://www.postgresql.org/media/keys/ACCC4CF8.asc -o "$work/pgdg.asc"
pg_fingerprint=$(gpg --batch --show-keys --with-colons "$work/pgdg.asc" 2>/dev/null | awk -F: '$1=="fpr" {print $10; exit}')
[[ $pg_fingerprint == B97B0AFCAA1A47F044F244A07FCC7D46ACCC4CF8 ]] || fail 'assinante do repositorio PostgreSQL divergente.'
curl --proto '=https' --tlsv1.2 --fail --silent --show-error \
    https://packages.adoptium.net/artifactory/api/gpg/key/public -o "$work/adoptium.asc"
gpg --batch --show-keys "$work/adoptium.asc" >/dev/null 2>&1 || fail 'chave publica Adoptium invalida.'

cat > "$work/pgdg.sources" <<'EOF'
Types: deb
URIs: https://apt.postgresql.org/pub/repos/apt
Suites: noble-pgdg
Architectures: amd64
Components: main
Signed-By: /etc/apt/keyrings/unifef-pgdg.asc
EOF
cat > "$work/adoptium.sources" <<'EOF'
Types: deb
URIs: https://packages.adoptium.net/artifactory/deb
Suites: noble
Architectures: amd64
Components: main
Signed-By: /etc/apt/keyrings/unifef-adoptium.asc
EOF
install_public_file() {
    local source=$1 destination=$2
    if [[ -e $destination ]] && ! cmp -s "$source" "$destination"; then
        fail "arquivo de repositorio existente diverge: $destination"
    fi
    install -o root -g root -m 0644 "$source" "$destination"
}
install_public_file "$work/pgdg.asc" /etc/apt/keyrings/unifef-pgdg.asc
install_public_file "$work/adoptium.asc" /etc/apt/keyrings/unifef-adoptium.asc
install_public_file "$work/pgdg.sources" /etc/apt/sources.list.d/unifef-pgdg.sources
install_public_file "$work/adoptium.sources" /etc/apt/sources.list.d/unifef-adoptium.sources

printf 'Instalando Temurin Java 17, PostgreSQL 17 e ferramentas de video...\n'
stage=packages
apt-get update </dev/null
apt-get install -y --no-install-recommends temurin-17-jdk postgresql-17 postgresql-client-17 ffmpeg </dev/null

java_bin=/usr/lib/jvm/temurin-17-jdk-amd64/bin/java
[[ -x $java_bin ]] || fail 'Java 17 Temurin nao encontrado no caminho esperado.'
"$java_bin" -version 2>&1
"$java_bin" -version 2>&1 | grep -q 'version "17\.' || fail 'a versao Java instalada nao e 17.'
/usr/lib/postgresql/17/bin/psql --version

# This new cluster is local only. App role/password/database are a later step.
stage=postgresql
printf 'Configurando PostgreSQL 17 em loopback...\n'
config=/etc/postgresql/17/main/postgresql.conf
[[ -f $config && ! -L $config ]] || fail 'arquivo de configuracao PostgreSQL inesperado.'
backup="$state/postgresql.conf.before-$(date -u +%Y%m%dT%H%M%SZ)-$$"
install -o root -g root -m 0600 "$config" "$backup"
config_temp=$(mktemp /etc/postgresql/17/main/.unifef-config-XXXXXXXX)
write_postgresql_settings "$config" "$config_temp"
chown --reference="$config" "$config_temp"
chmod --reference="$config" "$config_temp"
# Ask PostgreSQL itself to parse the candidate before replacing/restarting.
# -C reads configuration and exits; it does not start a database server.
parsed_listen=$(runuser -u postgres -- /usr/lib/postgresql/17/bin/postgres \
    -D /var/lib/postgresql/17/main -c "config_file=$config_temp" -C listen_addresses </dev/null)
[[ $parsed_listen == 127.0.0.1 ]] || fail 'a configuracao candidata nao passou na validacao de loopback.'
parsed_encryption=$(runuser -u postgres -- /usr/lib/postgresql/17/bin/postgres \
    -D /var/lib/postgresql/17/main -c "config_file=$config_temp" -C password_encryption </dev/null)
[[ $parsed_encryption == scram-sha-256 ]] || fail 'a configuracao candidata nao passou na validacao SCRAM.'
mv -- "$config_temp" "$config"
config_temp=
systemctl enable postgresql >/dev/null
systemctl restart postgresql@17-main
fi
stage=postgresql-check
systemctl is-active --quiet postgresql@17-main || fail 'PostgreSQL 17 nao esta ativo.'
psql_args=(-X -At --host=/var/run/postgresql --port=5432 --dbname=postgres)
[[ $(runuser -u postgres -- /usr/lib/postgresql/17/bin/psql "${psql_args[@]}" -c 'SHOW data_directory' </dev/null) == /var/lib/postgresql/17/main ]] || fail 'cluster PostgreSQL diferente do preparado.'
[[ $(runuser -u postgres -- /usr/lib/postgresql/17/bin/psql "${psql_args[@]}" -c 'SHOW listen_addresses' </dev/null) == 127.0.0.1 ]] || fail 'PostgreSQL nao esta restrito ao loopback.'
[[ $(runuser -u postgres -- /usr/lib/postgresql/17/bin/psql "${psql_args[@]}" -c 'SHOW password_encryption' </dev/null) == scram-sha-256 ]] || fail 'SCRAM nao confirmado no PostgreSQL.'

# Allow the established SSH port before activating the firewall; never reset rules.
stage=firewall
printf 'Configurando firewall com acesso SSH preservado...\n'
configure_firewall
ss -lnt
date -u '+%Y-%m-%dT%H:%M:%SZ' > "$state/prepare.completed"
chmod 0600 "$state/prepare.completed"
if [[ -e /var/run/reboot-required ]]; then
    printf 'O Ubuntu indica reinicio pendente. Este roteiro nao reinicia a VPS.\n'
fi
printf 'UNIFEF_VPS_PREPARED_OK\n'
