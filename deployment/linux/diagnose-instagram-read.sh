#!/usr/bin/env bash
set -euo pipefail
umask 077
[[ $(id -u) == 0 && $(hostname -s) == vps73354 && -n ${SSH_CONNECTION:-} ]] || exit 1
kit=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
cd -- "$kit"
sha256sum --quiet -c SHA256SUMS
[[ $# == 1 && $1 =~ ^[a-f0-9]{64}$ && $(sha256sum /opt/unifef-comunica/mkoperation.jar | cut -d' ' -f1) == "$1" ]] || exit 1
work=$(mktemp -d /var/tmp/unifef-instagram-read-XXXXXXXX)
cleanup(){ rm -f -- "$work/accounts.json" "$work/images.json" "$work/attempts.json" "$work/fetches.json" "$work/InstagramReadDiagnostics.java" "$work"/*.jar; rmdir -- "$work"; }
trap cleanup EXIT
python3 - "$work" <<'PY'
import pathlib,sys,zipfile
p=pathlib.Path(sys.argv[1])
with zipfile.ZipFile('/opt/unifef-comunica/mkoperation.jar') as jar:
    for n in ('jackson-annotations-2.21.jar','jackson-core-3.1.7.jar','jackson-databind-3.1.7.jar'):
        (p/n).write_bytes(jar.read('BOOT-INF/lib/'+n))
PY
cp -- "$kit/InstagramReadDiagnostics.java" "$work/InstagramReadDiagnostics.java"
psql=(runuser -u postgres -- /usr/lib/postgresql/17/bin/psql -X -qAt -h /var/run/postgresql -p 5432 -v ON_ERROR_STOP=1 -d mkoperation_staging)
"${psql[@]}" -c "BEGIN READ ONLY; SELECT COALESCE(json_agg(x),'[]'::json) FROM (SELECT c.account_id,c.instagram_user_id,c.username,c.status,c.token_expires_at>CURRENT_TIMESTAMP AS token_not_expired,c.granted_scopes AS scopes,encode(c.token_ciphertext,'base64') AS ciphertext FROM instagram_connections c WHERE c.username IN ('curso.sistemas','instituicaofef') ORDER BY c.username) x; COMMIT;" > "$work/accounts.json"
"${psql[@]}" -c "BEGIN READ ONLY; SELECT COALESCE(json_agg(x),'[]'::json) FROM (SELECT m.position,m.content_type,m.digest,encode(m.data,'base64') AS bytes FROM publication_media m JOIN publications p ON p.id=m.publication_id AND p.content_revision=m.content_revision WHERE p.id=(SELECT d.publication_id FROM publication_destinations d WHERE d.current AND d.execution_mode='REAL' AND d.account_username IN ('curso.sistemas','instituicaofef') AND d.last_attempt_at IS NOT NULL ORDER BY d.last_attempt_at DESC LIMIT 1) AND m.content_type IN ('image/png','image/jpeg') AND octet_length(m.data)<=12000000 ORDER BY m.position LIMIT 1) x; COMMIT;" > "$work/images.json"
"${psql[@]}" <<'SQL' > "$work/attempts.json"
BEGIN READ ONLY;
SELECT COALESCE(json_agg(x),'[]'::json) FROM (
 SELECT d.id AS destination_id,d.publication_id,d.account_username AS username,d.status,p.format,
 a.state AS attempt_state,a.attempt_key,
 (SELECT m.id FROM publication_media m WHERE m.publication_id=p.id AND m.content_revision=p.content_revision ORDER BY m.position LIMIT 1) AS media_id,
 (d.current AND d.content_revision=p.content_revision) AS current_revision,
 (u.active AND NOT u.activation_pending) AS publisher_active,(u.role='MARKETING' AND u.can_publish) AS publisher_can_publish,
 (u.access_version=d.confirmed_access_version) AS access_version_matches,
 (u.publishing_version=d.confirmed_publishing_version) AS publishing_version_matches,
 (p.content_revision=d.confirmed_revision) AS confirmed_revision_matches,
 (c.revision=a.connection_revision) AS connection_revision_matches,
 (SELECT h.code FROM publication_attempts h WHERE h.destination_id=d.id ORDER BY h.attempted_at DESC LIMIT 1) AS latest_code
 FROM publication_destinations d JOIN publications p ON p.id=d.publication_id
 LEFT JOIN real_publication_attempts a ON a.destination_id=d.id
 LEFT JOIN app_users u ON u.id=d.confirmed_by LEFT JOIN instagram_connections c ON c.account_id=d.account_id
 WHERE d.current AND d.execution_mode='REAL' AND d.account_username IN ('curso.sistemas','instituicaofef') AND d.last_attempt_at IS NOT NULL
 ORDER BY d.last_attempt_at DESC LIMIT 10
) x;
COMMIT;
SQL
journalctl -u unifef-comunica --since '30 minutes ago' -n 2000 --no-pager -o json | java -cp "$work/*" "$work/InstagramReadDiagnostics.java" --sanitize-fetches > "$work/fetches.json"
timeout 90s java -cp "$work/*" "$work/InstagramReadDiagnostics.java" "$work/accounts.json" "$work/images.json" "$work/attempts.json" "$work/fetches.json"
# No database writes, service restart, OAuth mutation or publication request.
