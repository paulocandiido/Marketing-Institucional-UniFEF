#!/usr/bin/env bash
# Fresh presentation instance only. Never imports the PC's users, database or tokens.
set -Eeuo pipefail
umask 077
export LC_ALL=C.UTF-8 DEBIAN_FRONTEND=noninteractive NEEDRESTART_MODE=l
stage=preflight
trap 'result=$?; printf "Implantacao interrompida na etapa %s, linha %s (codigo %s).\nNao redefina senhas nem recrie o banco; preserve este resultado.\n" "$stage" "$LINENO" "$result" >&2' ERR
fail() { printf 'Implantacao interrompida: %s\n' "$*" >&2; exit 1; }
curl() { command curl --connect-timeout 5 --max-time 15 "$@"; }
[[ $# == 0 && $(id -u) == 0 && -n ${SSH_CONNECTION:-} ]] || fail 'execute pela conexao SSH conferida, como root.'
[[ $(hostname -s) == vps73354 ]] || fail 'VPS diferente da preparada.'
. /etc/os-release
[[ $ID == ubuntu && $VERSION_ID == 24.04 ]] || fail 'Ubuntu 24.04 exigido.'
[[ -f /var/lib/unifef-deployment/prepare.completed ]] || fail 'base ainda nao preparada.'
[[ ! -e /var/run/reboot-required ]] || fail 'ha reinicio pendente; concluir e inspecionar antes de instalar.'
for tool in openssl python3 curl sha256sum; do command -v "$tool" >/dev/null || fail "ferramenta ausente: $tool"; done
systemctl is-active --quiet postgresql@17-main
ufw status verbose | grep -q '^Status: active$' || fail 'firewall nao esta ativo.'
ufw status verbose | grep -Eq '^22/tcp[[:space:]]+ALLOW IN' || fail 'SSH nao esta liberado.'
package=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
cd -- "$package"
sha256sum --quiet -c SHA256SUMS
jar_hash=$(sha256sum mkoperation.jar | cut -d' ' -f1)
host=vps73354.publiccloud.com.br
stage=public-dns
# getent uses NSS, including /etc/hosts/cloud-init entries. Report that result
# for diagnosis, but validate the public records over verified HTTPS instead.
local_addresses=$(getent ahostsv4 "$host" | awk '{print $1}' | sort -u) || local_addresses=indisponivel
printf 'Resolucao local (diagnostico): %s\n' "$local_addresses"
dns_check=$(mktemp -d)
cleanup_dns() { rm -f -- "$dns_check/A.json" "$dns_check/AAAA.json"; rmdir -- "$dns_check"; }
trap cleanup_dns EXIT
curl --silent --show-error --fail --proto '=https' --max-filesize 65536 \
    "https://dns.google/resolve?name=$host&type=A&edns_client_subnet=0.0.0.0/0" > "$dns_check/A.json"
curl --silent --show-error --fail --proto '=https' --max-filesize 65536 \
    "https://dns.google/resolve?name=$host&type=AAAA&edns_client_subnet=0.0.0.0/0" > "$dns_check/AAAA.json"
python3 "$package/validate-public-dns.py" "$dns_check/A.json" "$dns_check/AAAA.json"
cleanup_dns
trap - EXIT
# Reject unexpected public services instead of repurposing another application.
while read -r endpoint; do
    case "$endpoint" in
        127.*|\[::1\]:*|*:22) ;;
        *:80|*:443) [[ -f /var/lib/unifef-deployment/preview.started ]] || fail 'portas web ja utilizadas.' ;;
        *) fail "servico publico inesperado: $endpoint" ;;
    esac
done < <(ss -H -lnt | awk '{print $4}')
state=/var/lib/unifef-deployment
config=/etc/unifef-comunica
credentials=$config/credentials
app=/opt/unifef-comunica
psql=(runuser -u postgres -- /usr/lib/postgresql/17/bin/psql -X -qAt -v ON_ERROR_STOP=1)

stage=ownership
if [[ ! -f $state/preview.started ]]; then
    [[ ! -e $config && ! -e $app && ! -e /etc/systemd/system/unifef-comunica.service ]] || fail 'arquivos de outra instalacao encontrados.'
    ! getent passwd unifef-preview >/dev/null || fail 'usuario de servico ja existe.'
    [[ -z $("${psql[@]}" -d postgres -c "SELECT 1 FROM pg_roles WHERE rolname='unifef_preview'") ]] || fail 'papel PostgreSQL ja existe.'
    [[ -z $("${psql[@]}" -d postgres -c "SELECT 1 FROM pg_database WHERE datname='mkoperation_staging'") ]] || fail 'banco de apresentacao ja existe.'
    printf '%s\n' "$jar_hash" > "$state/preview.started"
else
    [[ $(cat "$state/preview.started") == "$jar_hash" ]] || fail 'retomada exige o mesmo pacote; atualizacao precisa de procedimento proprio.'
fi
for path in "$config" "$credentials" "$app"; do [[ ! -L $path ]] || fail 'diretorio simbolico inesperado.'; done
install -d -m 0700 "$config" "$credentials"
install -d -m 0755 "$app"

stage=credentials
if [[ ! -f $credentials/MKOP_DB_PASSWORD ]]; then
    generated=$(openssl rand -hex 32); printf '%s' "$generated" > "$credentials/MKOP_DB_PASSWORD"; unset generated
fi
if [[ ! -f $credentials/MKOP_MFA_ENCRYPTION_KEY ]]; then
    generated=$(openssl rand -base64 32); printf '%s' "$generated" > "$credentials/MKOP_MFA_ENCRYPTION_KEY"; unset generated
fi
chmod 0600 "$credentials/MKOP_DB_PASSWORD" "$credentials/MKOP_MFA_ENCRYPTION_KEY"
if [[ ! -f $state/preview.admin ]]; then
    printf '\nPrimeiro acesso da Direcao. Estes dados ficam somente na VPS.\n'
    read -r -p 'Seu nome completo: ' admin_name </dev/tty
    read -r -p 'Usuario pessoal (letras minusculas, numeros, ponto, _ ou -): ' admin_username </dev/tty
    read -r -p 'Seu e-mail: ' admin_email </dev/tty
    [[ -n $admin_name && ${#admin_name} -le 150 && $admin_username =~ ^[a-z0-9._-]{3,100}$ && $admin_email =~ ^[^[:space:]@]+@[^[:space:]@]+\.[^[:space:]@]+$ && ${#admin_email} -le 254 ]] || fail 'nome, usuario ou e-mail invalido.'
    read -r -s -p 'Escolha sua senha (16 a 72 caracteres; nao enviar na conversa): ' initial_password </dev/tty
    printf '\n'
    read -r -s -p 'Confirme a senha: ' confirmation </dev/tty
    printf '\n'
    [[ $initial_password == "$confirmation" ]] || fail 'senhas diferentes; execute novamente.'
    printf '%s' "$initial_password" | python3 -c 'import sys; p=sys.stdin.buffer.read(); assert 16<=len(p.decode("utf-8")) and len(p)<=72 and p.strip(), "Senha fora da politica"' || fail 'use pelo menos 16 caracteres e no maximo 72 bytes UTF-8.'
    printf '%s' "$admin_name" > "$credentials/MKOP_BOOTSTRAP_NAME"
    printf '%s' "$admin_username" > "$credentials/MKOP_BOOTSTRAP_USERNAME"
    printf '%s' "$admin_email" > "$credentials/MKOP_BOOTSTRAP_EMAIL"
    printf '%s' "$initial_password" > "$credentials/MKOP_BOOTSTRAP_PASSWORD"
    printf '%s\n' "$admin_username" > "$state/preview.admin"
    unset initial_password confirmation admin_name admin_email
fi
admin_username=$(cat "$state/preview.admin")
[[ $admin_username =~ ^[a-z0-9._-]{3,100}$ ]] || fail 'registro do primeiro usuario invalido.'

stage=database
if [[ -z $("${psql[@]}" -d postgres -c "SELECT 1 FROM pg_roles WHERE rolname='unifef_preview'") ]]; then
    db_password=$(cat "$credentials/MKOP_DB_PASSWORD")
    [[ $db_password =~ ^[0-9a-f]{64}$ ]] || fail 'credencial PostgreSQL invalida.'
    printf "CREATE ROLE unifef_preview LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION PASSWORD '%s';\n" "$db_password" | "${psql[@]}" -d postgres >/dev/null
    unset db_password
fi
[[ $("${psql[@]}" -d postgres -c "SELECT NOT (rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls) AND rolcanlogin FROM pg_roles WHERE rolname='unifef_preview'") == t ]] || fail 'permissoes PostgreSQL inesperadas.'
if [[ -z $("${psql[@]}" -d postgres -c "SELECT 1 FROM pg_database WHERE datname='mkoperation_staging'") ]]; then
    "${psql[@]}" -d postgres -c 'CREATE DATABASE mkoperation_staging OWNER unifef_preview'
fi
[[ $("${psql[@]}" -d postgres -c "SELECT pg_get_userbyid(datdba) FROM pg_database WHERE datname='mkoperation_staging'") == unifef_preview ]] || fail 'proprietario do banco divergente.'
"${psql[@]}" -d mkoperation_staging -c 'REVOKE CONNECT ON DATABASE mkoperation_staging FROM PUBLIC; REVOKE CREATE ON SCHEMA public FROM PUBLIC;'
bootstrap=true
if [[ $("${psql[@]}" -d mkoperation_staging -c "SELECT to_regclass('public.app_users') IS NOT NULL") == t ]]; then
    user_count=$("${psql[@]}" -d mkoperation_staging -c 'SELECT count(*) FROM app_users')
    if [[ $user_count != 0 ]]; then
        [[ $("${psql[@]}" -d mkoperation_staging -c "SELECT count(*) FROM app_users WHERE username='$admin_username' AND role='MANAGEMENT' AND active=true") == 1 ]] || fail 'primeiro acesso nao corresponde ao registro desta instalacao.'
        bootstrap=false
    fi
fi

stage=service
if ! getent passwd unifef-preview >/dev/null; then
    useradd --system --user-group --home-dir /var/lib/unifef-comunica --shell /usr/sbin/nologin unifef-preview
fi
[[ $(getent passwd unifef-preview | cut -d: -f7) == /usr/sbin/nologin ]] || fail 'usuario de servico possui shell inesperado.'
install -o root -g root -m 0644 mkoperation.jar "$app/mkoperation.jar"
cat > "$config/runtime.env" <<EOF
SPRING_PROFILES_ACTIVE=linux-preview
MKOP_DB_URL=jdbc:postgresql://127.0.0.1:5432/mkoperation_staging
MKOP_DB_USERNAME=unifef_preview
MKOP_PUBLIC_ORIGIN=https://$host
MKOP_DB_MIGRATIONS_ENABLED=true
MKOP_BOOTSTRAP_ENABLED=$bootstrap
EOF
install -o root -g root -m 0644 unifef-comunica.service /etc/systemd/system/unifef-comunica.service
install -d -m 0755 /etc/systemd/system/unifef-comunica.service.d
write_bootstrap_override() {
    if [[ $bootstrap == true ]]; then
        cat > /etc/systemd/system/unifef-comunica.service.d/bootstrap.conf <<'EOF'
[Service]
Restart=no
LoadCredential=MKOP_BOOTSTRAP_NAME:/etc/unifef-comunica/credentials/MKOP_BOOTSTRAP_NAME
LoadCredential=MKOP_BOOTSTRAP_USERNAME:/etc/unifef-comunica/credentials/MKOP_BOOTSTRAP_USERNAME
LoadCredential=MKOP_BOOTSTRAP_EMAIL:/etc/unifef-comunica/credentials/MKOP_BOOTSTRAP_EMAIL
LoadCredential=MKOP_BOOTSTRAP_PASSWORD:/etc/unifef-comunica/credentials/MKOP_BOOTSTRAP_PASSWORD
EOF
    else
        rm -f /etc/systemd/system/unifef-comunica.service.d/bootstrap.conf
    fi
}
wait_for_app() {
    local attempt
    for attempt in {1..90}; do
        if curl --silent --fail http://127.0.0.1:8080/api/runtime > "$state/preview-runtime.json"; then
            python3 -c 'import json,sys; r=json.load(open(sys.argv[1])); assert r["localDemo"] is False and r["needsSetup"] is False and r["simulationEnabled"] is True and r["institutionalApprovalRequired"] is False' "$state/preview-runtime.json"
            return
        fi
        systemctl is-active --quiet unifef-comunica || return 1
        sleep 2
    done
    return 1
}
write_bootstrap_override
systemd-analyze verify /etc/systemd/system/unifef-comunica.service
systemctl daemon-reload
systemctl enable unifef-comunica
systemctl restart unifef-comunica
wait_for_app || fail 'aplicacao nao confirmou inicializacao; consultar status do servico antes de retomar.'
# The bootstrap runner creates the first user after the web server starts.
for attempt in {1..30}; do
    [[ $("${psql[@]}" -d mkoperation_staging -c "SELECT count(*) FROM app_users WHERE username='$admin_username' AND role='MANAGEMENT' AND active=true") == 1 ]] && break
    sleep 1
done
[[ $("${psql[@]}" -d mkoperation_staging -c "SELECT count(*) FROM app_users WHERE username='$admin_username' AND role='MANAGEMENT' AND active=true") == 1 ]] || fail 'criacao do primeiro acesso nao confirmada.'
bootstrap=false
sed -i 's/^MKOP_BOOTSTRAP_ENABLED=true$/MKOP_BOOTSTRAP_ENABLED=false/;s/^MKOP_DB_MIGRATIONS_ENABLED=true$/MKOP_DB_MIGRATIONS_ENABLED=false/' "$config/runtime.env"
write_bootstrap_override
systemctl daemon-reload
systemctl restart unifef-comunica
wait_for_app
for name in NAME USERNAME EMAIL PASSWORD; do rm -f -- "$credentials/MKOP_BOOTSTRAP_$name"; done
[[ $(curl --silent -o /dev/null -w '%{http_code}' http://127.0.0.1:8080/api/publications) == 401 ]] || fail 'consulta anonima nao foi bloqueada.'

stage=https
if ! command -v caddy >/dev/null; then
    apt-get update
    apt-get install --yes caddy
    systemctl stop caddy
fi
if [[ ! -f $state/preview.caddy-original ]]; then
    cp -p /etc/caddy/Caddyfile "$state/preview.caddy-original"
fi
install -o root -g caddy -m 0644 Caddyfile /etc/caddy/Caddyfile
caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
ufw --dry-run allow 80/tcp comment 'UniFEF HTTPS validation' >/dev/null
ufw --dry-run allow 443/tcp comment 'UniFEF HTTPS' >/dev/null
ufw allow 80/tcp comment 'UniFEF HTTPS validation'
ufw allow 443/tcp comment 'UniFEF HTTPS'
systemctl enable caddy
systemctl restart caddy
for attempt in {1..60}; do
    if curl --silent --fail --resolve "$host:443:127.0.0.1" "https://$host/api/runtime" > "$state/preview-https.json"; then break; fi
    sleep 2
done
curl --silent --fail --resolve "$host:443:127.0.0.1" "https://$host/api/runtime" > "$state/preview-https.json"
python3 -c 'import json,sys; r=json.load(open(sys.argv[1])); assert r["localDemo"] is False and r["simulationEnabled"] is True' "$state/preview-https.json"
[[ $(curl --silent --resolve "$host:443:127.0.0.1" -o /dev/null -w '%{http_code}' "https://$host/api/publications") == 401 ]] || fail 'HTTPS nao bloqueou consulta anonima.'
[[ $(curl --silent -o /dev/null -w '%{http_code}' --resolve "$host:80:127.0.0.1" "http://$host/") == 308 ]] || fail 'HTTP nao confirmou redirecionamento para HTTPS.'
date -u +%FT%TZ > "$state/preview.completed"
printf '\nUNIFEF_PREVIEW_DEPLOYED_OK\nEndereco: https://%s\nUsuario: %s\nEnvios ao Instagram: SIMULADOS.\n' "$host" "$admin_username"
