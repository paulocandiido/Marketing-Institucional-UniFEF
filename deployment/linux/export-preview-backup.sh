#!/usr/bin/env bash
# Export + authenticated crypto round trip + restore into a NEW disposable database.
set -Eeuo pipefail
umask 077
export LC_ALL=C.UTF-8
stage=preflight
trap 'code=$?; printf "Backup interrompido na etapa %s (codigo %s). O banco online nao foi substituido.\n" "$stage" "$code" >&2' ERR
fail() { printf 'Backup interrompido: %s\n' "$*" >&2; exit 1; }
[[ $(id -u) == 0 && ( $# == 1 || $# == 2 && $2 == --include-meta ) && $1 =~ ^[0-9a-f]{32}$ ]] || fail 'execute como root com identificador valido.'
[[ $(hostname -s) == vps73354 && -n ${SSH_CONNECTION:-} ]] || fail 'use a conexao SSH conferida da VPS.'
[[ -f /var/lib/unifef-deployment/preview.completed ]] || fail 'implantacao de apresentacao nao concluida.'
config=/etc/unifef-comunica
profile=$(sed -n 's/^SPRING_PROFILES_ACTIVE=//p' "$config/runtime.env")
[[ $profile == linux-preview || $profile == linux-instagram-test ]] || fail 'perfil da instancia nao autorizado para este backup.'
for line in 'MKOP_DB_URL=jdbc:postgresql://127.0.0.1:5432/mkoperation_staging' 'MKOP_BOOTSTRAP_ENABLED=false'; do
    [[ $(grep -Fxc "$line" "$config/runtime.env") == 1 ]] || fail 'configuracao de apresentacao divergente.'
done
kit=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
cd -- "$kit"
sha256sum --quiet -c SHA256SUMS
java=/usr/lib/jvm/temurin-17-jdk-amd64/bin/java
pg=/usr/lib/postgresql/17/bin
[[ -x $java && -x $pg/pg_dump && -x $pg/pg_restore ]] || fail 'Java/PostgreSQL 17 ausentes.'
systemctl is-active --quiet postgresql@17-main
mfa=$config/credentials/MKOP_MFA_ENCRYPTION_KEY
[[ -f $mfa && ! -L $mfa && $(stat -c '%u:%a' "$mfa") == 0:600 ]] || fail 'chave MFA privada nao encontrada.'
backup_id=$1
base=/var/backups/unifef-comunica
[[ ! -L $base ]] || fail 'pasta de backup simbolica recusada.'
install -d -o root -g root -m 0700 "$base"
exec 9> "$base/.export.lock"
flock -n 9 || fail 'ja existe uma exportacao em andamento.'
output=$base/unifef-preview-$backup_id.ufbackup
report=$base/unifef-preview-$backup_id.json
[[ ! -e $output && ! -e $report ]] || fail 'identificador de backup ja utilizado.'
psql=(runuser -u postgres -- "$pg/psql" -X -qAt -h /var/run/postgresql -p 5432 -v ON_ERROR_STOP=1)
size=$("${psql[@]}" -d mkoperation_staging -c "SELECT pg_database_size(current_database())")
free_bytes=$(df -B1 --output=avail "$base" | tail -n 1 | tr -d ' ')
[[ $size =~ ^[0-9]+$ && $free_bytes =~ ^[0-9]+$ && $free_bytes -gt $((size * 4 + 536870912)) ]] || fail 'espaco insuficiente para exportar e testar a restauracao.'
work=$(mktemp -d "$base/.work-XXXXXXXX")
restore_db=unifef_restorecheck_$backup_id
restore_created=false
restore_oid=''
cleanup() {
    local status=$?
    trap - EXIT
    set +e
    unset password confirmation
    if [[ $restore_created == true ]]; then
        current_oid=$("${psql[@]}" -d postgres -c "SELECT oid FROM pg_database WHERE datname='$restore_db' AND pg_get_userbyid(datdba)='postgres'" 2>/dev/null)
        if [[ $restore_oid =~ ^[0-9]+$ && $current_oid == "$restore_oid" ]]; then
            runuser -u postgres -- "$pg/dropdb" --no-password -h /var/run/postgresql -p 5432 "$restore_db" 2>/dev/null || status=1
        else
            printf 'Banco descartavel preservado para diagnostico; identidade nao confirmada.\n' >&2
            status=1
        fi
    fi
    # A terminated JVM may not run its finally block. Remove only its exact
    # temporary output patterns in our private work directory, never recurse.
    shopt -s nullglob
    for partial in "$work"/encrypted.ufbackup.partial-* "$work"/roundtrip.zip.partial-*; do
        name=${partial##*/}
        if [[ $name =~ ^(encrypted\.ufbackup|roundtrip\.zip)\.partial-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$ && -f $partial && ! -L $partial ]]; then
            rm -f -- "$partial" || status=1
        fi
    done
    for name in database.dump bundle.zip roundtrip.zip checked.dump encrypted.ufbackup export.stderr report.json; do rm -f -- "$work/$name"; done
    rmdir -- "$work" || status=1
    exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

stage=password
printf '\nEscolha uma senha exclusiva para proteger esta copia. Guarde-a para uma recuperacao futura.\n'
read -r -s -p 'Senha do backup (minimo 16 caracteres): ' password </dev/tty
printf '\n'
read -r -s -p 'Confirme a senha do backup: ' confirmation </dev/tty
printf '\n'
[[ $password == "$confirmation" && ${#password} -ge 16 ]] || fail 'senhas diferentes ou com menos de 16 caracteres.'
unset confirmation

stage=dump
printf 'Exportando uma fotografia consistente do PostgreSQL...\n'
runuser -u postgres -- "$pg/pg_dump" --no-password -h /var/run/postgresql -p 5432 --format=custom --no-owner --no-privileges -d mkoperation_staging > "$work/database.dump" 2> "$work/export.stderr"
meta_arguments=()
if [[ $profile == linux-instagram-test || $# == 2 ]]; then meta_arguments=(--meta-credentials "$config/credentials"); fi
python3 "$kit/portable-package.py" pack --dump "$work/database.dump" --mfa-file "$mfa" --output "$work/bundle.zip" "${meta_arguments[@]}"
original_zip=$(sha256sum "$work/bundle.zip" | cut -d' ' -f1)
rm -- "$work/database.dump"

stage=encryption
printf '%s\n' "$password" | "$java" "$kit/PortableBackup.java" encrypt "$work/bundle.zip" "$work/encrypted.ufbackup" > /dev/null 2> "$work/export.stderr"
printf '%s\n' "$password" | "$java" "$kit/PortableBackup.java" decrypt "$work/encrypted.ufbackup" "$work/roundtrip.zip" > /dev/null 2> "$work/export.stderr"
unset password
[[ $(sha256sum "$work/roundtrip.zip" | cut -d' ' -f1) == "$original_zip" ]] || fail 'conferencia criptografica divergente.'
rm -- "$work/bundle.zip"
python3 "$kit/portable-package.py" verify --zip "$work/roundtrip.zip" --dump-output "$work/checked.dump"
rm -- "$work/roundtrip.zip"

stage=restore-check
printf 'Testando restauracao em banco novo descartavel, sem iniciar a aplicacao...\n'
runuser -u postgres -- "$pg/createdb" --no-password -h /var/run/postgresql -p 5432 --template=template0 "$restore_db" 2> "$work/export.stderr"
restore_created=true
restore_oid=$("${psql[@]}" -d postgres -c "SELECT oid FROM pg_database WHERE datname='$restore_db'")
[[ $restore_oid =~ ^[0-9]+$ ]] || fail 'identidade do banco descartavel nao confirmada.'
"${psql[@]}" -d postgres -c "REVOKE CONNECT ON DATABASE \"$restore_db\" FROM PUBLIC"
runuser -u postgres -- "$pg/pg_restore" --no-password -h /var/run/postgresql -p 5432 --exit-on-error --single-transaction --no-owner --no-privileges --dbname="$restore_db" < "$work/checked.dump" 2> "$work/export.stderr"
restored=$("${psql[@]}" -d "$restore_db" -c "SELECT (SELECT count(*) FROM app_users WHERE role='MANAGEMENT' AND active AND NOT activation_pending)>0 AND (SELECT count(*) FROM flyway_schema_history)>0 AND NOT EXISTS(SELECT 1 FROM flyway_schema_history WHERE NOT success) AND to_regclass('public.publication_media') IS NOT NULL AND to_regclass('public.audit_logs') IS NOT NULL AND to_regclass('public.user_second_factors') IS NOT NULL")
[[ $restored == t ]] || fail 'restauracao nao confirmou estrutura e acesso da Direcao.'
[[ $("${psql[@]}" -d postgres -c "SELECT oid FROM pg_database WHERE datname='$restore_db' AND pg_get_userbyid(datdba)='postgres'") == "$restore_oid" ]] || fail 'identidade do banco descartavel mudou.'
runuser -u postgres -- "$pg/dropdb" --no-password -h /var/run/postgresql -p 5432 "$restore_db" 2> "$work/export.stderr"
restore_created=false

stage=delivery
cipher_hash=$(sha256sum "$work/encrypted.ufbackup" | cut -d' ' -f1)
cipher_size=$(stat -c %s "$work/encrypted.ufbackup")
python3 - "$backup_id" "$cipher_hash" "$cipher_size" > "$work/report.json" <<'PY'
import datetime,json,sys
print(json.dumps({"format":"UNIFEF-LINUX-BACKUP-CHECK-1","backupId":sys.argv[1],"fileName":"unifef-preview-"+sys.argv[1]+".ufbackup","sha256":sys.argv[2],"bytes":int(sys.argv[3]),"createdAt":datetime.datetime.now(datetime.timezone.utc).isoformat(),"databaseName":"mkoperation_staging","cryptoRoundTripVerified":True,"isolatedRestoreVerified":True,"liveDatabaseReplaced":False},indent=2))
PY
# Exclusive hard links publish only verified files, without overwriting an older copy.
ln -- "$work/encrypted.ufbackup" "$output"
ln -- "$work/report.json" "$report"
chmod 0600 "$output" "$report"
printf '\nUNIFEF_VPS_BACKUP_VERIFIED_OK\nCopia protegida e restauracao isolada conferidas.\n'
