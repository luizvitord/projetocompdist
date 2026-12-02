"""Autenticação e prefixos exercitados com o mesmo Caddy usado na Azure."""
import base64
import http.client
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import importlib.util
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import tempfile
import threading
import time
import unittest

SOURCE = Path(__file__).resolve().parents[1] / 'admin-access.py'


def module():
    spec = importlib.util.spec_from_file_location('admin_access', SOURCE)
    result = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(result)
    return result


class AdminRoutesTest(unittest.TestCase):
    def test_confirmed_release_accepts_verified_rollback_but_not_failed_recovery(self):
        app = module()
        sha = 'a' * 40
        self.assertEqual(app.confirmed_commit({'status': 'applied', 'commit': sha}), sha)
        self.assertEqual(app.confirmed_commit({'status': 'rolled_back', 'commit': sha,
                                             'activeCommit': sha, 'rollback': 'succeeded'}), sha)
        for status in ({'status': 'rollback_failed', 'commit': sha},
                       {'status': 'rolled_back', 'commit': sha, 'activeCommit': None},
                       {'status': 'deploying', 'commit': sha}):
            with self.subTest(status=status), self.assertRaises(ValueError):
                app.confirmed_commit(status)

    def test_rejects_injected_upstream_or_hash(self):
        app = module()
        services = dict(grafana='10.43.0.2:3000', prometheus='10.43.0.3:9090', mailpit='10.43.0.4:8025')
        for password in ('plaintext', '$2a$14$bad\nrespond 200', ''):
            with self.subTest(password=password), self.assertRaises(ValueError):
                app.render_routes(services, password)
        services['mailpit'] = '10.43.0.4:8025\nrespond 200'
        with self.assertRaises(ValueError):
            app.render_routes(services, '$2a$14$' + 'A' * 53)

    def test_caddy_enforces_auth_before_redirect_and_proxy(self):
        binary = os.environ.get('CADDY_BIN') or shutil.which('caddy')
        if not binary:
            self.skipTest('Defina CADDY_BIN para executar o teste real de HTTP (obrigatório no CI).')
        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                payload = json.dumps({'path': self.path, 'authorization': self.headers.get('Authorization')}).encode()
                self.send_response(200)
                self.end_headers()
                self.wfile.write(payload)
            def log_message(self, *args):
                pass
        backend = ThreadingHTTPServer(('127.0.0.1', 0), Handler)
        threading.Thread(target=backend.serve_forever, daemon=True).start()
        self.addCleanup(backend.server_close)
        self.addCleanup(backend.shutdown)
        with socket.socket() as sock:
            sock.bind(('127.0.0.1', 0))
            port = sock.getsockname()[1]
        password = 'local-test-password'
        hashed = subprocess.run([binary, 'hash-password'], input=password, capture_output=True, text=True, check=True).stdout.strip()
        services = {name: f'127.0.0.1:{backend.server_port}' for name in ('grafana', 'prometheus', 'mailpit')}
        with tempfile.TemporaryDirectory() as directory:
            config = Path(directory) / 'Caddyfile'
            config.write_text('{\n admin off\n auto_https off\n}\n' + f'http://127.0.0.1:{port} {{\n'
                              + module().render_routes(services, hashed)
                              + '\nhandle {\n respond "app" 200\n}\n}\n')
            with open(Path(directory) / 'caddy.log', 'wb') as log:
                process = subprocess.Popen([binary, 'run', '--config', str(config), '--adapter', 'caddyfile'], stdout=log, stderr=log)
                try:
                    for _ in range(100):
                        try:
                            connection = socket.create_connection(('127.0.0.1', port), timeout=.1)
                            connection.close()
                            break
                        except OSError:
                            if process.poll() is not None:
                                self.fail('Caddy encerrou: ' + (Path(directory) / 'caddy.log').read_text())
                            time.sleep(.05)
                    def request(path, credential=None):
                        conn = http.client.HTTPConnection('127.0.0.1', port, timeout=5)
                        headers = {} if credential is None else {'Authorization': 'Basic ' + base64.b64encode(credential.encode()).decode()}
                        conn.request('GET', path, headers=headers)
                        response = conn.getresponse()
                        result = (response.status, dict(response.getheaders()), response.read())
                        conn.close()
                        return result
                    for name in services:
                        for path in (f'/{name}', f'/{name}/', f'/{name}/api/test', f'/{name}//api/test', f'/{name}%2fapi/test'):
                            with self.subTest(path=path):
                                self.assertEqual(401, request(path)[0])
                                self.assertEqual(401, request(path, 'admin:wrong')[0])
                        status, headers, _ = request(f'/{name}', 'admin:' + password)
                        self.assertEqual(308, status)
                        self.assertEqual(f'/{name}/', headers['Location'])
                        status, _, body = request(f'/{name}/api/test?q=1', 'admin:' + password)
                        self.assertEqual(200, status)
                        data = json.loads(body)
                        self.assertEqual('/api/test?q=1' if name == 'prometheus' else f'/{name}/api/test?q=1', data['path'])
                        self.assertIsNone(data['authorization'])
                    self.assertEqual((200, b'app'), (request('/login')[0], request('/login')[2]))
                finally:
                    process.terminate()
                    process.wait(timeout=10)


if __name__ == '__main__':
    unittest.main()
