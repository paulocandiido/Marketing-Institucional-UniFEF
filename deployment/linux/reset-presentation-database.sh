#!/usr/bin/env bash
# Explicit, one-time presentation reset. No DROP, TRUNCATE or audit-trigger bypass.
set -Eeuo pipefail
umask 077
export LC_ALL=C.UTF-8
fail(){ printf 'Limpeza interrompida: %s\n' "$*" >&2; exit 1; }
[[ $# == 5 && $1 =~ ^[a-f0-9]{32}$ && $2 =~ ^[a-f0-9]{32}$ && $3 =~ ^[a-f0-9]{64}$ && $4 =~ ^[a-f0-9]{64}$ && ( $5 == none || $5 =~ ^[a-f0-9]{32}$ ) ]] || fail 'argumentos invalidos.'
[[ $(id -u) == 0 && $(hostname -s) == vps73354 && -n ${SSH_CONNECTION:-} ]] || fail 'use o SSH root conferido.'
request=$1;backup_id=$2;backup_hash=$3;jar_hash=$4;previous_request=$5
kit=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
cd -- "$kit";sha256sum --quiet -c SHA256SUMS
# The postgres OS user cannot traverse /root. Keep its cwd accessible and
# let the root shell open private SQL/dump files before passing stdin.
cd /
config=/etc/unifef-comunica/runtime.env
state=/var/lib/unifef-deployment/presentation-reset-$request
candidate=unifef_reset_$request
archive=unifef_before_reset_$request
pg=/usr/lib/postgresql/17/bin
psql=(runuser -u postgres -- "$pg/psql" -X -qAt -h /var/run/postgresql -p 5432 -v ON_ERROR_STOP=1)
[[ ! -L $config && ! -L $state && -f /var/lib/unifef-deployment/preview.completed ]] || fail 'instalacao ou caminhos divergentes.'
for line in 'MKOP_DB_URL=jdbc:postgresql://127.0.0.1:5432/mkoperation_staging' 'MKOP_BOOTSTRAP_ENABLED=false' 'SPRING_PROFILES_ACTIVE=linux-instagram-test'; do
  [[ $(grep -Fxc "$line" "$config") == 1 ]] || fail 'configuracao da apresentacao divergente.'
done
! grep -Eq '^(MKOPERATION_SHARED_MEDIA_DIRECTORY|MKOPERATION_RECOVERY_MAIL_DIRECTORY|SPRING_APPLICATION_JSON|JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS)=' "$config" || fail 'armazenamento personalizado exige revisao.'
[[ $(sha256sum /opt/unifef-comunica/mkoperation.jar | cut -d' ' -f1) == "$jar_hash" ]] || fail 'a versao instalada mudou.'
exec 8> /var/lib/unifef-deployment/.instagram-test.lock
flock -n 8 || fail 'outra manutencao em andamento.'
systemctl is-active --quiet postgresql@17-main
wait_for_application(){
  local n
  for n in {1..60}; do
    if curl --silent --fail --connect-timeout 2 --max-time 4 http://127.0.0.1:8080/api/runtime > "$state/runtime.json"; then
      if python3 - "$state/runtime.json" <<'PY'
import json,sys
r=json.load(open(sys.argv[1]));sys.exit(0 if r.get('needsSetup') is False and r.get('localDemo') is False else 1)
PY
      then return 0; fi
    fi
    systemctl is-active --quiet unifef-comunica || return 1
    sleep 2
  done
  return 1
}
swap(){
  "${psql[@]}" -d postgres -v incoming="$1" -v outgoing="$2" -v current_oid="$3" -v incoming_oid="$4" -v swap_mode="$5" < "$kit/swap-presentation-database.sql" >/dev/null
}
[[ ! -L /var/lib/unifef-comunica && ! -L /var/lib/unifef-comunica/.local ]] || fail 'pasta de estado simbolica recusada.'
private_base=/var/lib/unifef-comunica/.local
for name in shared-media recovery-mail; do [[ ! -L $private_base/$name ]] || fail 'pasta privada simbolica recusada.';done
if [[ -f $state/completed ]]; then
  [[ $("${psql[@]}" -d postgres -c "SELECT oid FROM pg_database WHERE datname='mkoperation_staging'") == "$(cat "$state/new.oid")" ]] || fail 'banco mudou depois da limpeza.'
  wait_for_application || fail 'servico indisponivel; nao repetir a limpeza.'
  printf 'UNIFEF_PRESENTATION_RESET_OK\nLimpeza anterior conferida; nenhum novo dado foi removido.\n';exit 0
fi
[[ ! -e $state ]] || fail 'ha uma tentativa incompleta; conferir o estado antes de continuar.'
if [[ $previous_request != none ]]; then
  prior=/var/lib/unifef-deployment/presentation-reset-$previous_request
  [[ ! -L $prior && -f $prior/old.oid && ! -f $prior/completed ]] || fail 'a tentativa anterior nao e uma falha preparada; nao repetir a limpeza.'
  prior_oid=$(cat "$prior/old.oid")
  [[ $prior_oid =~ ^[0-9]+$ && $("${psql[@]}" -d postgres -c "SELECT oid FROM pg_database WHERE datname='mkoperation_staging' AND pg_get_userbyid(datdba)='unifef_preview'") == "$prior_oid" ]] || fail 'retorno ao banco original nao confirmado; nao repetir a limpeza.'
fi
systemctl is-active --quiet unifef-comunica
[[ $("${psql[@]}" -d mkoperation_staging -c "SELECT count(*) FROM publication_destinations WHERE current AND execution_mode='REAL' AND status IN ('SENDING','SCHEDULED')") == 0 ]] || fail 'conclua ou suspenda os envios/agendamentos reais antes da limpeza.'
python3 - "$backup_id" "$backup_hash" <<'PY'
import datetime,hashlib,json,pathlib,sys
i,h=sys.argv[1:];base=pathlib.Path('/var/backups/unifef-comunica');r=json.loads((base/('unifef-preview-'+i+'.json')).read_text())
assert r['backupId']==i and r['sha256']==h and r['databaseName']=='mkoperation_staging'
assert r['isolatedRestoreVerified'] is True and r['cryptoRoundTripVerified'] is True and r['liveDatabaseReplaced'] is False
age=(datetime.datetime.now(datetime.timezone.utc)-datetime.datetime.fromisoformat(r['createdAt'])).total_seconds()
if not 0<=age<=3600:
    raise SystemExit('Limpeza interrompida: o backup excedeu a janela de uma hora ou sua data esta no futuro. Execute reset-linux-presentation.ps1 sem -Retry/-Resume para criar uma copia nova.')
d=hashlib.sha256()
with (base/('unifef-preview-'+i+'.ufbackup')).open('rb') as f:
    for block in iter(lambda:f.read(1048576),b''):d.update(block)
assert d.hexdigest()==h
PY
old_oid=$("${psql[@]}" -d postgres -c "SELECT oid FROM pg_database WHERE datname='mkoperation_staging' AND pg_get_userbyid(datdba)='unifef_preview'")
[[ $old_oid =~ ^[0-9]+$ ]] || fail 'identidade do banco online divergente.'
[[ $("${psql[@]}" -d mkoperation_staging -c "SELECT count(*) FROM app_users WHERE username='paulo.candido' AND role='MANAGEMENT' AND active AND NOT activation_pending") == 1 ]] || fail 'seu acesso ativo da Direcao nao foi encontrado.'
[[ $("${psql[@]}" -d postgres -c "SELECT count(*) FROM pg_database WHERE datname IN ('$candidate','$archive')") == 0 ]] || fail 'nomes de preparacao ja existem.'
install -d -m 0700 "$state" "$state/private" "$state/new-private"
printf '%s\n' "$old_oid" > "$state/old.oid"
sha256sum "$config" > "$state/config.sha256"
stopped=false;new_oid=''
finish(){
  local code=$? active_oid
  trap - EXIT;set +e
  if [[ $code != 0 && $stopped == true ]]; then
    systemctl stop unifef-comunica
    active_oid=$("${psql[@]}" -d postgres -c "SELECT oid FROM pg_database WHERE datname='mkoperation_staging'")
    if [[ -n $new_oid && $active_oid == "$new_oid" ]]; then
      if ! swap "$archive" "$candidate" "$new_oid" "$old_oid" rollback; then
        printf 'Retorno automatico nao confirmado; servico mantido parado. Preserve o estado %s.\n' "$request" >&2;exit 1
      fi
    elif [[ $active_oid != "$old_oid" ]]; then
      printf 'Identidade divergente; servico mantido parado para diagnostico.\n' >&2;exit 1
    fi
    for name in shared-media recovery-mail; do
      if [[ -d $state/private/$name && ! -L $state/private/$name ]]; then
        if [[ -e $private_base/$name ]]; then
          [[ ! -L $private_base/$name && ! -e $state/new-private/$name ]] || exit 1
          mv -T -- "$private_base/$name" "$state/new-private/$name" || exit 1
        fi
        mv -T -- "$state/private/$name" "$private_base/$name" || exit 1
      fi
    done
    systemctl start unifef-comunica
    if wait_for_application; then printf 'Banco anterior retomado; limpeza nao concluida.\n' >&2
    else printf 'Servico precisa de diagnostico; nenhum banco foi apagado.\n' >&2;fi
  fi
  # Plain exports stay only for the operation; the encrypted backup and previous DB remain.
  for name in schema.dump app_users.bin user_second_factors.bin management_recovery_keys.bin flyway_schema_history.bin verify.bin; do
    rm -f -- "$state/$name"
  done
  exit "$code"
}
trap finish EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP
stopped=true
systemctl stop unifef-comunica
[[ $("${psql[@]}" -d mkoperation_staging -c "SELECT count(*) FROM publication_destinations WHERE current AND execution_mode='REAL' AND status IN ('SENDING','SCHEDULED')") == 0 ]] || fail 'um envio iniciou durante a preparacao; banco anterior sera retomado.'
size=$("${psql[@]}" -d mkoperation_staging -c "SELECT pg_database_size(current_database())")
free=$(df -B1 --output=avail "$state" | tail -n1 | tr -d ' ')
[[ $size =~ ^[0-9]+$ && $free =~ ^[0-9]+$ && $free -gt $((size+536870912)) ]] || fail 'espaco insuficiente para preparar uma base nova.'
runuser -u postgres -- "$pg/pg_dump" --no-password -h /var/run/postgresql -p 5432 --format=custom --schema-only --no-owner --no-privileges -d mkoperation_staging > "$state/schema.dump"
for table in app_users user_second_factors management_recovery_keys flyway_schema_history; do
  where=''
  if [[ $table == app_users ]]; then where=" WHERE username='paulo.candido'"
  elif [[ $table != flyway_schema_history ]]; then where=" WHERE user_id=(SELECT id FROM app_users WHERE username='paulo.candido')";fi
  "${psql[@]}" -d mkoperation_staging -c "COPY (SELECT * FROM public.$table$where) TO STDOUT WITH (FORMAT binary)" > "$state/$table.bin"
done
runuser -u postgres -- "$pg/createdb" --no-password -h /var/run/postgresql -p 5432 --template=template0 --owner=unifef_preview "$candidate"
new_oid=$("${psql[@]}" -d postgres -c "SELECT oid FROM pg_database WHERE datname='$candidate' AND pg_get_userbyid(datdba)='unifef_preview'")
[[ $new_oid =~ ^[0-9]+$ ]] || fail 'identidade da base nova nao confirmada.'
printf '%s\n' "$new_oid" > "$state/new.oid"
"${psql[@]}" -d postgres -c "REVOKE CONNECT ON DATABASE $candidate FROM PUBLIC"
runuser -u postgres -- "$pg/pg_restore" --no-password -h /var/run/postgresql -p 5432 --exit-on-error --single-transaction --no-owner --no-privileges --role=unifef_preview --dbname="$candidate" < "$state/schema.dump"
if grep -Fxq 'MKOP_DB_USERNAME=unifef_runtime' "$config"; then
  # Restore omits ACLs deliberately. Reapply the restricted runtime before the candidate can become active.
  "${psql[@]}" -d "$candidate" < "$kit/database-runtime-privileges.sql" >/dev/null
fi
for table in app_users user_second_factors management_recovery_keys flyway_schema_history; do
  "${psql[@]}" -d "$candidate" -c "COPY public.$table FROM STDIN WITH (FORMAT binary)" < "$state/$table.bin"
  "${psql[@]}" -d "$candidate" -c "COPY (SELECT * FROM public.$table) TO STDOUT WITH (FORMAT binary)" > "$state/verify.bin"
  cmp --silent "$state/$table.bin" "$state/verify.bin" || fail 'dados de acesso ou migracoes nao correspondem.'
done
"${psql[@]}" -d "$candidate" -v keep_username=paulo.candido < "$kit/verify-presentation-database.sql" >/dev/null
"${psql[@]}" -d "$candidate" -c "INSERT INTO audit_logs (id,actor_id,action,resource_type,resource_id,details,created_at) SELECT '$request'::uuid,id,'PRESENTATION_DATABASE_RESET','USER',id,'Base de apresentacao limpa por solicitacao do proprietario.',CURRENT_TIMESTAMP FROM app_users WHERE username='paulo.candido'"
for name in shared-media recovery-mail; do
  if [[ -e $private_base/$name ]]; then
    [[ -d $private_base/$name && ! -L $private_base/$name ]] || fail 'pasta privada inesperada.'
    mv -T -- "$private_base/$name" "$state/private/$name"
  fi
done
swap "$candidate" "$archive" "$old_oid" "$new_oid" apply
sha256sum --quiet -c "$state/config.sha256"
systemctl start unifef-comunica
wait_for_application || fail 'inicializacao da apresentacao nao confirmada.'
[[ $(curl --silent --connect-timeout 5 --max-time 10 -o /dev/null -w '%{http_code}' https://vps73354.publiccloud.com.br/api/users) == 401 ]] || fail 'bloqueio anonimo nao confirmado.'
[[ $("${psql[@]}" -d mkoperation_staging -c "SELECT (SELECT count(*) FROM app_users)=1 AND (SELECT count(*) FROM courses)=0 AND (SELECT count(*) FROM instagram_accounts)=0 AND (SELECT count(*) FROM publications)=0") == t ]] || fail 'base nova nao corresponde ao recorte solicitado.'
date -u +%FT%TZ > "$state/completed"
stopped=false
printf 'UNIFEF_PRESENTATION_RESET_OK\nUsuario preservado: paulo.candido. Cursos, perfis, conexoes, publicacoes e demais usuarios removidos da base ativa. Entre novamente no site.\n'
