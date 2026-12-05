#!/usr/bin/env bash
# Owner-approved catalog only: no profiles, credentials, migrations or service restart.
set -Eeuo pipefail
umask 077
export LC_ALL=C.UTF-8
fail(){ printf 'Cadastro dos cursos interrompido: %s\n' "$*" >&2; exit 1; }
[[ $# == 2 && $1 =~ ^[a-f0-9]{32}$ && $2 =~ ^[a-f0-9]{64}$ ]] || fail 'argumentos invalidos.'
[[ $(id -u) == 0 && $(hostname -s) == vps73354 && -n ${SSH_CONNECTION:-} ]] || fail 'use o SSH root conferido.'
request=$1; expected_jar=$2
kit=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
cd -- "$kit"
sha256sum --quiet -c SHA256SUMS
sql_hash=$(sha256sum register-unifef-courses.sql | cut -d' ' -f1)
cd /
config=/etc/unifef-comunica/runtime.env
jar=/opt/unifef-comunica/mkoperation.jar
state=/var/lib/unifef-deployment
[[ -f $state/preview.completed && ! -L $state && -f $config && ! -L $config && -f $jar && ! -L $jar ]] || fail 'instalacao divergente.'
for line in 'MKOP_DB_URL=jdbc:postgresql://127.0.0.1:5432/mkoperation_staging' 'MKOP_BOOTSTRAP_ENABLED=false'; do
  [[ $(grep -Fxc "$line" "$config") == 1 ]] || fail 'banco ou bootstrap divergente.'
done
[[ $(grep -Ec '^SPRING_PROFILES_ACTIVE=(linux-preview|linux-instagram-test)$' "$config") == 1 ]] || fail 'perfil do servidor divergente.'
[[ $(sha256sum "$jar" | cut -d' ' -f1) == "$expected_jar" ]] || fail 'a versao instalada mudou; confira antes de cadastrar.'
exec 8> "$state/.instagram-test.lock"
flock -n 8 || fail 'outra manutencao em andamento.'
systemctl is-active --quiet unifef-comunica
systemctl is-active --quiet postgresql@17-main
pg=/usr/lib/postgresql/17/bin
psql=(runuser -u postgres -- "$pg/psql" -X -qAt --no-password -h /var/run/postgresql -p 5432 -v ON_ERROR_STOP=1)
[[ $("${psql[@]}" -d postgres -c "SELECT count(*) FROM pg_database WHERE datname='mkoperation_staging' AND pg_get_userbyid(datdba)='unifef_preview'") == 1 ]] || fail 'identidade do banco divergente.'
# Root opens the private SQL; the postgres OS user receives stdin, never a /root path.
result=$("${psql[@]}" -d mkoperation_staging -v actor_username=paulo.candido < "$kit/register-unifef-courses.sql")
[[ $(sha256sum "$jar" | cut -d' ' -f1) == "$expected_jar" ]] || fail 'a aplicacao mudou durante a conferência; nao repetir instaladores.'
receipt="$state/course-catalog-$request.json"
[[ ! -L $receipt ]] || fail 'comprovante simbolico recusado.'
python3 - "$result" "$request" "$sql_hash" "$receipt" <<'PY'
import datetime,json,pathlib,sys
data=json.loads(sys.argv[1])
assert type(data) is dict and data.get('requested')==32
for key in ('requested','created','existing','inactiveExisting'):
    assert type(data.get(key)) is int and 0<=data[key]<=32
assert data['created']+data['existing']==32 and data['inactiveExisting']<=data['existing']
data.update(format='UNIFEF-COURSE-CATALOG-1',requestId=sys.argv[2],catalogSha256=sys.argv[3],
            databaseName='mkoperation_staging',applicationUnchanged=True,
            completedAtUtc=datetime.datetime.now(datetime.timezone.utc).isoformat())
rendered=json.dumps(data,separators=(',',':'))
pathlib.Path(sys.argv[4]).write_text(rendered+'\n',encoding='utf-8')
print(rendered)
PY
