"""Caddy 2.6.2 logging smoke test: loopback only, public synthetic values, no external server."""
import hashlib, http.client, http.server, json, os, pathlib, socket, subprocess, threading, time, uuid, zipfile

root = pathlib.Path(__file__).resolve().parents[1]
tools = root / '.local/security-tools/caddy-2.6.2'
archive = tools / 'caddy_2.6.2_windows_amd64.zip'
expected = '1454eb2de857fa091a00e62199bb5ea7840210a90a9b04f626f0cf3688cdf69ea736b497e3b8ac0f1b40bb9aba416bfa9e4eb9c33be166665ee0ce02a26cfd98'
assert hashlib.sha512(archive.read_bytes()).hexdigest() == expected
binary = tools / 'caddy.exe'
with zipfile.ZipFile(archive) as official:
    assert hashlib.sha256(binary.read_bytes()).digest() == hashlib.sha256(official.read('caddy.exe')).digest()
area = root / ('.local/caddy-security-test-' + uuid.uuid4().hex)
area.mkdir()
flags = subprocess.CREATE_NO_WINDOW if os.name == 'nt' else 0
adapted = subprocess.run([str(binary), 'adapt', '--adapter', 'caddyfile', '--config', str(root / 'deployment/linux/Caddyfile')],
                         capture_output=True, check=True, creationflags=flags, timeout=20)
config = json.loads(adapted.stdout)
server = next(iter(config['apps']['http']['servers'].values()))
assert server['read_header_timeout'] == 10_000_000_000 and server['read_timeout'] == 1_800_000_000_000
assert server['max_header_bytes'] == 32000
assert '1005000000' in json.dumps(server)

class Backend(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(401);self.send_header('Content-Length', '0');self.end_headers()
    def log_message(self, *_):
        pass

backend = http.server.ThreadingHTTPServer(('127.0.0.1', 0), Backend)
threading.Thread(target=backend.serve_forever, daemon=True).start()
probe = socket.socket();probe.bind(('127.0.0.1', 0));port = probe.getsockname()[1];probe.close()
server['listen'] = ['127.0.0.1:' + str(port)]
server['automatic_https'] = {'disable': True}
server.pop('tls_connection_policies', None)
config['apps'].pop('tls', None)
config['admin'] = {'disabled': True}
config['storage'] = {'module': 'file_system', 'root': str(area / 'tls')}

def replace_upstream(node):
    if isinstance(node, dict):
        if node.get('handler') == 'reverse_proxy':
            for upstream in node['upstreams']:
                upstream['dial'] = '127.0.0.1:' + str(backend.server_port)
        for child in node.values():replace_upstream(child)
    elif isinstance(node, list):
        for child in node:replace_upstream(child)

replace_upstream(server)
access_log = area / 'access.log'
for logger in config['logging']['logs'].values():
    if logger.get('writer', {}).get('output') == 'file':logger['writer']['filename'] = str(access_log)
config_file = area / 'Caddy.json';config_file.write_text(json.dumps(config))
output = (area / 'process.log').open('wb')
test_env = dict(os.environ, APPDATA=str(area / 'appdata'), XDG_CONFIG_HOME=str(area / 'config'), XDG_DATA_HOME=str(area / 'data'))
process = subprocess.Popen([str(binary), 'run', '--config', str(config_file)], stdout=output, stderr=output, creationflags=flags, env=test_env)
try:
    for attempt in range(60):
        if process.poll() is not None:raise AssertionError('Local Caddy exited; inspect synthetic process log')
        try:
            with socket.create_connection(('127.0.0.1', port), timeout=.2):break
        except OSError:time.sleep(.1)
    else:raise AssertionError('Loopback Caddy did not start')
    connection = http.client.HTTPConnection('127.0.0.1', port, timeout=5)
    connection.request('GET', '/api/meta/media/synthetic?signature=SYNTHETIC_SECRET_URL&code=SYNTHETIC_OAUTH_CODE', headers={
        'Host': 'vps73354.publiccloud.com.br', 'Cookie': 'JSESSIONID=SYNTHETIC_COOKIE', 'Authorization': 'Bearer SYNTHETIC_BEARER'})
    response = connection.getresponse();assert response.status == 401;response.read();connection.close()
    for attempt in range(30):
        if access_log.exists() and access_log.stat().st_size:break
        time.sleep(.1)
finally:
    process.terminate()
    try:process.wait(timeout=5)
    except subprocess.TimeoutExpired:process.kill();process.wait(timeout=5)
    backend.shutdown();backend.server_close();output.close()
text = access_log.read_text()
for secret in ('SYNTHETIC_SECRET_URL', 'SYNTHETIC_OAUTH_CODE', 'SYNTHETIC_COOKIE', 'SYNTHETIC_BEARER'):
    assert secret not in text, 'Synthetic sensitive value leaked into access log'
entry = json.loads(text.splitlines()[-1]);assert entry['status'] == 401
assert 'uri' not in entry['request'] and 'headers' not in entry['request'] and 'resp_headers' not in entry
print('CADDY_SECURITY_HTTP_AND_REDACTION_OK')
