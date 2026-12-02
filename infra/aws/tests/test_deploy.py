import base64
import copy
import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path
import tarfile
import tempfile
import unittest
from unittest.mock import patch

MODULE = Path(__file__).resolve().parents[1] / 'deploy.py'
spec = importlib.util.spec_from_file_location('aws_deploy', MODULE)
deploy = importlib.util.module_from_spec(spec)
spec.loader.exec_module(deploy)
REPO = 'luizvitord/projetocompdist'
SHA = 'a' * 40
SERVICES = ('api-gateway', 'usuarios-service', 'gestao-administrativa-service',
            'gestao-escolar-service', 'notificacao-service', 'frontend')


def bundle(entries=None):
    stream = io.BytesIO()
    with tarfile.open(fileobj=stream, mode='w:gz') as archive:
        for name, data, kind in entries or [
            ('k8s/base/kustomization.yaml', b'resources: []\n', tarfile.REGTYPE),
            ('k8s/overlays/aws/kustomization.yaml', b'resources: []\n', tarfile.REGTYPE),
        ]:
            info = tarfile.TarInfo(name)
            info.type = kind
            info.size = len(data) if kind == tarfile.REGTYPE else 0
            info.linkname = '/tmp/escape' if kind == tarfile.SYMTYPE else ''
            archive.addfile(info, io.BytesIO(data) if info.size else None)
    return stream.getvalue()


def release(payload):
    return {'schemaVersion': 1, 'repository': REPO, 'commit': SHA,
            'images': {name: f'ghcr.io/{REPO}/{name}@sha256:' + 'b' * 64 for name in SERVICES},
            'bundle': {'url': f'https://github.com/{REPO}/releases/download/deploy-{SHA}/deploy.tar.gz',
                       'sha256': hashlib.sha256(payload).hexdigest()}}


class ReleaseTests(unittest.TestCase):
    def test_incomplete_or_foreign_release_cannot_deploy(self):
        valid = release(bundle())
        for mutate in (lambda x: x['images'].pop('frontend'),
                       lambda x: x['images'].update(frontend='ghcr.io/evil/frontend@sha256:' + 'b' * 64),
                       lambda x: x['bundle'].update(url='https://evil.test/deploy.tar.gz'),
                       lambda x: x.update(commit='short'),
                       lambda x: x.update(schemaVersion=True)):
            invalid = copy.deepcopy(valid)
            mutate(invalid)
            with self.subTest(invalid=invalid), self.assertRaises(deploy.DeployError):
                deploy.validate_release(invalid, REPO, 'deploy-' + SHA)
        deploy.validate_release(valid, REPO, 'deploy-' + SHA)
        with self.assertRaises(deploy.DeployError):
            deploy.validate_release(valid, REPO, 'deploy-' + 'c' * 40)

    def test_checksum_is_checked_before_any_file_is_written(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaises(deploy.DeployError):
                deploy.extract_bundle(bundle(), Path(directory), '0' * 64)
            self.assertEqual(list(Path(directory).iterdir()), [])

    def test_archive_cannot_escape_or_deliver_secrets_or_links(self):
        for name, kind in [('../escape.yaml', tarfile.REGTYPE),
                           ('/tmp/escape.yaml', tarfile.REGTYPE),
                           ('k8s/base/../../escape.yaml', tarfile.REGTYPE),
                           ('k8s/overlays/aws/.secrets/jwt.env', tarfile.REGTYPE),
                           ('k8s/base/link.yaml', tarfile.SYMTYPE)]:
            payload = bundle([(name, b'x', kind)])
            with tempfile.TemporaryDirectory() as directory, self.subTest(name=name):
                with self.assertRaises(deploy.DeployError):
                    deploy.extract_bundle(payload, Path(directory), hashlib.sha256(payload).hexdigest())
                self.assertEqual(list(Path(directory).iterdir()), [])

    def test_valid_archive_is_extracted(self):
        payload = bundle()
        with tempfile.TemporaryDirectory() as directory:
            deploy.extract_bundle(payload, Path(directory), hashlib.sha256(payload).hexdigest())
            self.assertEqual((Path(directory) / 'k8s/base/kustomization.yaml').read_text(), 'resources: []\n')


class FakeCluster:
    def __init__(self, fail_rollout=False, secret=None):
        self.applied = []
        self.fail_rollout = fail_rollout
        self.secret = secret
        self.calls = []

    def __call__(self, args, data=None):
        self.calls.append(args)
        if args[0] == 'kustomize':
            path = Path(args[1])
            self.assert_private = (path.parent / 'aws/.secrets/jwt.env').stat().st_mode & 0o777
            self.customization = json.loads((path / 'kustomization.yaml').read_text())
            return 'kind: List\napiVersion: v1\nitems: []\n'
        if 'get' in args and 'secret' in args:
            return json.dumps(self.secret) if self.secret else ''
        if 'create' in args and '--dry-run=client' in args:
            return json.dumps({'apiVersion': 'v1', 'kind': 'ConfigMap',
                               'metadata': {'name': 'fixture', 'namespace': 'distrischool'},
                               'data': {'test': 'true'}})
        if 'apply' in args:
            self.applied.append(data)
        if 'rollout' in args and self.fail_rollout:
            raise deploy.DeployError('rollout failed')
        return ''


class ReconcileTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        self.env = self.directory / 'app.env'
        self.env.write_text('JWT_SECRET=' + 'x' * 48 + '\n' + '\n'.join(
            f'{key}=test-password' for key in ('POSTGRES_ADMINISTRATIVA_PASSWORD',
            'POSTGRES_ESCOLAR_PASSWORD', 'POSTGRES_USUARIOS_PASSWORD',
            'POSTGRES_NOTIFICACAO_PASSWORD', 'GRAFANA_ADMIN_PASSWORD')) + '\n')
        self.payload = bundle()
        self.manifest = release(self.payload)
        self.config = deploy.Config(repository=REPO, public_url='https://school.example',
                                    env_file=self.env, state_dir=self.directory / 'state')

    def reconcile(self, cluster, smoke=lambda url: None, bootstrap=False):
        return deploy.reconcile(self.manifest, self.payload, self.config, cluster, smoke, bootstrap)

    def test_success_is_private_idempotent_and_binds_public_url_and_digests(self):
        cluster = FakeCluster()
        self.assertEqual(self.reconcile(cluster), 'applied')
        self.assertEqual(cluster.assert_private, 0o600)
        state = self.config.state_dir / 'release.json'
        self.assertEqual(state.stat().st_mode & 0o777, 0o600)
        self.assertEqual(json.loads(state.read_text()), self.manifest)
        self.assertEqual(cluster.customization['images'][0]['digest'], 'sha256:' + 'b' * 64)
        self.assertIn('FRONTEND_URL=https://school.example',
                      cluster.customization['configMapGenerator'][0]['literals'])
        first_count = len(cluster.applied)
        self.assertEqual(self.reconcile(cluster), 'unchanged')
        self.assertEqual(len(cluster.applied), first_count)
        self.assertEqual(self.env.read_text().count('JWT_SECRET='), 1)

    def test_rollout_or_smoke_failure_does_not_mark_release_applied(self):
        for cluster, smoke in [(FakeCluster(fail_rollout=True), lambda url: None),
                               (FakeCluster(), lambda url: (_ for _ in ()).throw(deploy.DeployError('smoke failed')))]:
            with self.subTest(rollout=cluster.fail_rollout), self.assertRaises(deploy.DeployError):
                self.reconcile(cluster, smoke)
            self.assertFalse((self.config.state_dir / 'release.json').exists())
            self.assertEqual(json.loads((self.config.state_dir / 'status.json').read_text())['status'], 'failed')

    def test_missing_env_prevents_even_bootstrap_apply(self):
        self.env.write_text('JWT_SECRET=\n')
        cluster = FakeCluster()
        with self.assertRaises(deploy.DeployError):
            self.reconcile(cluster, bootstrap=True)
        self.assertFalse(cluster.applied)

    def test_conflicting_existing_secret_prevents_apply(self):
        cluster = FakeCluster(secret={'data': {'POSTGRES_PASSWORD': base64.b64encode(b'different').decode()}})
        with self.assertRaises(deploy.DeployError):
            self.reconcile(cluster)
        self.assertFalse(cluster.applied)

    def test_bad_bundle_prevents_even_bootstrap_mutation(self):
        self.manifest['bundle']['sha256'] = '0' * 64
        cluster = FakeCluster()
        with self.assertRaises(deploy.DeployError):
            self.reconcile(cluster, bootstrap=True)
        self.assertFalse(cluster.applied)

    def test_changed_public_url_reapplies_same_release(self):
        self.reconcile(FakeCluster())
        self.config.public_url = 'https://new-school.example'
        cluster = FakeCluster()
        self.assertEqual(self.reconcile(cluster), 'applied')
        self.assertTrue(cluster.applied)

    def test_admin_interfaces_are_opt_in_and_legacy_status_stays_idempotent(self):
        cluster = FakeCluster()
        self.reconcile(cluster)
        self.assertNotIn('patches', cluster.customization)
        status_path = self.config.state_dir / 'status.json'
        status = json.loads(status_path.read_text())
        status.pop('adminInterfaces', None)
        status_path.write_text(json.dumps(status))
        self.assertEqual(self.reconcile(FakeCluster()), 'unchanged')

    def test_enabling_admin_interfaces_reapplies_legacy_release_once(self):
        self.reconcile(FakeCluster())
        status_path = self.config.state_dir / 'status.json'
        status = json.loads(status_path.read_text())
        status.pop('adminInterfaces', None)
        status_path.write_text(json.dumps(status))
        self.config.admin_interfaces = True
        cluster = FakeCluster()
        self.assertEqual(self.reconcile(cluster), 'applied')
        self.assertTrue(cluster.applied)
        self.assertIs(json.loads(status_path.read_text())['adminInterfaces'], True)
        self.assertEqual(self.reconcile(FakeCluster()), 'unchanged')

    def test_disabling_admin_interfaces_reapplies_without_subpath_patches(self):
        self.config.admin_interfaces = True
        self.reconcile(FakeCluster())
        self.config.admin_interfaces = False
        cluster = FakeCluster()
        self.assertEqual(self.reconcile(cluster), 'applied')
        self.assertNotIn('patches', cluster.customization)
        status = json.loads((self.config.state_dir / 'status.json').read_text())
        self.assertIs(status['adminInterfaces'], False)

    def test_admin_wrapper_sets_all_subpaths_and_keeps_existing_prometheus_args(self):
        self.config.admin_interfaces = True
        cluster = FakeCluster()
        self.reconcile(cluster)
        patches = cluster.customization.get('patches', [])
        strategic = {value['metadata']['name']: value for entry in patches
                     if isinstance(value := json.loads(entry['patch']), dict)}
        self.assertEqual(set(strategic), {'grafana', 'mailpit'})
        grafana = strategic['grafana']['spec']['template']['spec']['containers'][0]
        self.assertEqual(grafana['name'], 'grafana')
        self.assertEqual({entry['name']: entry['value'] for entry in grafana['env']}, {
            'GF_SERVER_ROOT_URL': 'https://school.example/grafana/',
            'GF_SERVER_SERVE_FROM_SUB_PATH': 'true'})
        for probe in ('startupProbe', 'readinessProbe', 'livenessProbe'):
            self.assertEqual(grafana[probe]['httpGet']['path'], '/grafana/api/health')
        mailpit = strategic['mailpit']['spec']['template']['spec']['containers'][0]
        self.assertEqual(mailpit['name'], 'mailpit')
        self.assertIn({'name': 'MP_WEBROOT', 'value': '/mailpit/'}, mailpit['env'])
        self.assertEqual(mailpit['readinessProbe']['httpGet']['path'], '/mailpit/readyz')
        self.assertEqual(mailpit['livenessProbe']['httpGet']['path'], '/mailpit/livez')
        prometheus = next(entry for entry in patches if entry.get('target', {}).get('name') == 'prometheus')
        args = ['--config.file=/etc/prometheus/prometheus.yml', '--storage.tsdb.retention.time=6h']
        for operation in json.loads(prometheus['patch']):
            self.assertEqual(operation['op'], 'add')
            self.assertEqual(operation['path'], '/spec/template/spec/containers/0/args/-')
            args.append(operation['value'])
        self.assertEqual(args, ['--config.file=/etc/prometheus/prometheus.yml',
                               '--storage.tsdb.retention.time=6h',
                               '--web.external-url=/prometheus/', '--web.route-prefix=/'])

    def test_admin_subpaths_survive_a_different_release_bundle(self):
        self.config.admin_interfaces = True
        first = FakeCluster()
        self.reconcile(first)
        self.manifest['commit'] = 'c' * 40
        self.manifest['bundle']['url'] = f'https://github.com/{REPO}/releases/download/deploy-' + 'c' * 40 + '/deploy.tar.gz'
        second = FakeCluster()
        self.assertEqual(self.reconcile(second), 'applied')
        self.assertTrue(second.customization.get('patches'))
        self.assertEqual(second.customization['patches'], first.customization['patches'])

    def test_cli_accepts_admin_flag_or_explicit_true_environment(self):
        for value, extra, expected in [('true', [], True), ('false', [], False),
                                       ('false', ['--admin-interfaces'], True)]:
            captured = []
            def capture(manifest, payload, config, **kwargs):
                captured.append(config)
                return 'applied'
            argv = ['deploy.py', '--public-url', self.config.public_url, '--env-file', str(self.env),
                    '--state-dir', str(self.config.state_dir), *extra]
            with self.subTest(value=value, extra=extra), patch.dict(os.environ, {'ADMIN_INTERFACES': value}), \
                    patch.object(deploy.sys, 'argv', argv), \
                    patch.object(deploy, 'fetch_release', return_value=(self.manifest, self.payload)), \
                    patch.object(deploy, 'reconcile', capture), patch('sys.stdout', new=io.StringIO()):
                self.assertEqual(deploy.main(), 0)
            self.assertIs(getattr(captured[0], 'admin_interfaces', None), expected)

    def test_changed_env_cannot_be_hidden_by_unchanged_release(self):
        self.reconcile(FakeCluster())
        cluster = FakeCluster(secret={'data': {'POSTGRES_PASSWORD': 'different'}})
        with self.assertRaises(deploy.DeployError):
            self.reconcile(cluster)
        self.assertFalse(cluster.applied)

    def test_prior_success_survives_a_failed_new_release(self):
        self.reconcile(FakeCluster())
        self.manifest['commit'] = 'c' * 40
        self.manifest['bundle']['url'] = f'https://github.com/{REPO}/releases/download/deploy-' + 'c' * 40 + '/deploy.tar.gz'
        with self.assertRaises(deploy.DeployError):
            self.reconcile(FakeCluster(fail_rollout=True))
        self.assertEqual(json.loads((self.config.state_dir / 'release.json').read_text())['commit'], SHA)


class FetchAndLockTests(unittest.TestCase):
    def metadata(self, prerelease):
        tag = 'deploy-' + SHA
        return {'tag_name': tag, 'draft': False, 'prerelease': prerelease,
                'assets': [{'name': name, 'browser_download_url': f'https://github.com/{REPO}/releases/download/{tag}/{name}'}
                           for name in ('release.json', 'deploy.tar.gz')]}

    def test_timer_rejects_prerelease_but_explicit_tag_accepts_it(self):
        payload = bundle()
        metadata = self.metadata(True)
        def download(url, limit):
            if url.startswith('https://api.github.com/'):
                return json.dumps(metadata).encode()
            if url.endswith('release.json'):
                return json.dumps(release(payload)).encode()
            return payload
        with patch.object(deploy, 'download', download):
            with self.assertRaises(deploy.DeployError):
                deploy.fetch_release(REPO)
            manifest, actual = deploy.fetch_release(REPO, 'deploy-' + SHA)
        self.assertEqual(manifest['commit'], SHA)
        self.assertEqual(actual, payload)

    def test_asset_from_another_release_is_rejected(self):
        metadata = self.metadata(False)
        metadata['assets'][0]['browser_download_url'] = 'https://evil.test/release.json'
        with patch.object(deploy, 'download', return_value=json.dumps(metadata).encode()):
            with self.assertRaises(deploy.DeployError):
                deploy.fetch_release(REPO)

    def test_lock_prevents_overlap_and_releases_after_error(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaises(RuntimeError):
                with deploy.deployment_lock(Path(directory)):
                    with self.assertRaises(deploy.DeployError):
                        with deploy.deployment_lock(Path(directory)):
                            self.fail('A segunda implantação adquiriu o lock')
                    raise RuntimeError('interrompeu')
            with deploy.deployment_lock(Path(directory)):
                pass


class FakeSocket:
    def __init__(self, reply=b'CONNECTED\nversion:1.2\n\n\0', valid_accept=True):
        self.reply = reply
        self.valid_accept = valid_accept
        self.incoming = bytearray()
        self.sent_frames = []

    def __enter__(self):
        return self

    def __exit__(self, *args):
        pass

    def recv(self, count):
        result = bytes(self.incoming[:count])
        del self.incoming[:count]
        return result

    def sendall(self, data):
        if data.startswith(b'GET '):
            key = next(line.split(b': ', 1)[1] for line in data.split(b'\r\n') if line.startswith(b'Sec-WebSocket-Key:'))
            accept = base64.b64encode(hashlib.sha1(key + b'258EAFA5-E914-47DA-95CA-C5AB0DC85B11').digest()) if self.valid_accept else b'invalid'
            self.incoming.extend(b'HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: ' + accept + b'\r\n\r\n')
            return
        length, offset = data[1] & 127, 2
        if length == 126:
            length, offset = int.from_bytes(data[2:4], 'big'), 4
        assert data[1] & 128, 'Frames do cliente precisam ser mascarados'
        mask = data[offset:offset+4]
        payload = bytes(byte ^ mask[i % 4] for i, byte in enumerate(data[offset+4:offset+4+length]))
        self.sent_frames.append((data[0] & 15, payload))
        if payload.startswith(b'CONNECT\n'):
            self.incoming.extend(bytes([0x81, len(self.reply)]) + self.reply)


class WebSocketTests(unittest.TestCase):
    def connect(self, connection):
        class TLS:
            def wrap_socket(self, raw, server_hostname):
                self.hostname = server_hostname
                return raw
        with patch.object(deploy.socket, 'create_connection', return_value=connection), patch.object(deploy.ssl, 'create_default_context', return_value=TLS()):
            deploy.websocket_smoke('https://school.example', 'private-token')

    def test_connect_authenticates_and_disconnects_after_connected(self):
        connection = FakeSocket()
        self.connect(connection)
        self.assertIn(b'Authorization:Bearer private-token\n', connection.sent_frames[0][1])
        self.assertEqual(connection.sent_frames[-2], (1, b'DISCONNECT\n\n\0'))
        self.assertEqual(connection.sent_frames[-1][0], 8)

    def test_stomp_error_is_failure_even_after_successful_upgrade(self):
        with self.assertRaises(deploy.DeployError) as caught:
            self.connect(FakeSocket(reply=b'ERROR\nmessage:private-token\n\n\0'))
        self.assertNotIn('private-token', str(caught.exception))

    def test_invalid_websocket_accept_prevents_token_transmission(self):
        connection = FakeSocket(valid_accept=False)
        with self.assertRaises(deploy.DeployError):
            self.connect(connection)
        self.assertEqual(connection.sent_frames, [])


if __name__ == '__main__':
    unittest.main()
