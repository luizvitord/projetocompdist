#!/usr/bin/env python3
"""Reconcilia uma release validada do DistriSchool, sem executar código do bundle."""
import argparse
import base64
from contextlib import contextmanager
from dataclasses import dataclass
import fcntl
import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path, PurePosixPath
import re
import socket
import ssl
import struct
import subprocess
import sys
import tarfile
import tempfile
import time
from urllib.parse import urlsplit
from urllib.request import Request, urlopen

SERVICES = ('api-gateway', 'usuarios-service', 'gestao-administrativa-service',
            'gestao-escolar-service', 'notificacao-service', 'frontend')
NAMESPACE = 'distrischool'
MAX_BUNDLE = 32 * 1024 * 1024


class DeployError(Exception):
    """Mensagem segura para o journal; nunca contém respostas ou credenciais."""


@dataclass
class Config:
    repository: str
    public_url: str
    env_file: Path
    state_dir: Path
    admin_interfaces: bool = False


def validate_release(manifest, repository, tag):
    if not re.fullmatch(r'[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+', repository):
        raise DeployError('Repositório inválido.')
    if not isinstance(manifest, dict) or type(manifest.get('schemaVersion')) is not int or manifest['schemaVersion'] != 1:
        raise DeployError('Schema de release inválido.')
    commit = manifest.get('commit', '')
    if manifest.get('repository') != repository or not isinstance(commit, str) or not re.fullmatch('[0-9a-f]{40}', commit):
        raise DeployError('Origem ou commit da release inválido.')
    if tag != 'deploy-' + commit:
        raise DeployError('A tag não corresponde ao commit da release.')
    images = manifest.get('images')
    if not isinstance(images, dict) or set(images) != set(SERVICES):
        raise DeployError('Release precisa das seis imagens.')
    for service in SERVICES:
        prefix = f'ghcr.io/{repository}/{service}@sha256:'
        if not isinstance(images[service], str) or not re.fullmatch(re.escape(prefix) + '[0-9a-f]{64}', images[service]):
            raise DeployError('Imagem sem digest ou fora do repositório permitido.')
    bundle = manifest.get('bundle')
    expected = f'https://github.com/{repository}/releases/download/{tag}/deploy.tar.gz'
    if (not isinstance(bundle, dict) or bundle.get('url') != expected or
            not isinstance(bundle.get('sha256'), str) or not re.fullmatch('[0-9a-f]{64}', bundle['sha256'])):
        raise DeployError('Bundle fora da release ou sem checksum válido.')


def extract_bundle(payload, destination, checksum):
    if hashlib.sha256(payload).hexdigest() != checksum:
        raise DeployError('Checksum do bundle não confere.')
    try:
        with tarfile.open(fileobj=io.BytesIO(payload), mode='r:gz') as archive:
            members = archive.getmembers()
            size = 0
            seen = set()
            # Valida a lista inteira antes de escrever; links e entradas especiais são proibidos.
            for member in members:
                path = PurePosixPath(member.name)
                allowed = path.parts[:2] == ('k8s', 'base') or path.parts[:3] == ('k8s', 'overlays', 'aws')
                if (path.is_absolute() or '..' in path.parts or not allowed or
                        any(part.startswith('.') for part in path.parts) or
                        not (member.isfile() or member.isdir()) or
                        (member.isfile() and path.suffix not in ('.yaml', '.yml', '.json')) or
                        member.name in seen):
                    raise DeployError('Bundle contém entrada não permitida.')
                seen.add(member.name)
                size += member.size
                if size > MAX_BUNDLE or len(members) > 1000:
                    raise DeployError('Bundle excede o limite de extração.')
            for required in ('k8s/base/kustomization.yaml', 'k8s/overlays/aws/kustomization.yaml'):
                if required not in seen:
                    raise DeployError('Bundle incompleto.')
            for member in members:
                target = destination / member.name
                if member.isdir():
                    target.mkdir(parents=True, exist_ok=True, mode=0o700)
                else:
                    target.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
                    with archive.extractfile(member) as source:
                        target.write_bytes(source.read())
    except (tarfile.TarError, OSError, ValueError) as error:
        raise DeployError('Não foi possível extrair o bundle.') from error


def env_helper():
    # Instalado pelo bootstrap junto ao reconciliador; nunca importa código baixado na release.
    candidate = Path(__file__).resolve().with_name('configurar-env.py')
    if not candidate.is_file():
        candidate = Path(__file__).resolve().parents[2] / 'scripts/configurar-env.py'
    if not candidate.is_file():
        raise DeployError('Helper confiável configurar-env.py não instalado.')
    spec = importlib.util.spec_from_file_location('distrischool_env', candidate)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def read_environment(path):
    try:
        return env_helper().read_env(path)
    except (ValueError, OSError) as error:
        raise DeployError('Arquivo ENV_FILE ausente ou inválido; valide as seis variáveis obrigatórias.') from error


def private_json(path, value):
    descriptor, temporary = tempfile.mkstemp(prefix='.pending-', dir=path.parent)
    try:
        with os.fdopen(descriptor, 'w', encoding='utf-8') as output:
            json.dump(value, output, indent=2)
            output.write('\n')
            output.flush()
            os.fsync(output.fileno())
        os.replace(temporary, path)
    finally:
        if os.path.exists(temporary):
            os.unlink(temporary)


@contextmanager
def deployment_lock(directory):
    directory.mkdir(parents=True, exist_ok=True, mode=0o700)
    with open(directory / 'deploy.lock', 'a', encoding='utf-8') as lock:
        os.chmod(lock.name, 0o600)
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError as error:
            raise DeployError('Outra implantação está em andamento.') from error
        try:
            yield
        finally:
            fcntl.flock(lock, fcntl.LOCK_UN)


def kubectl(args, data=None):
    try:
        result = subprocess.run(['kubectl', *args], input=data, text=True,
                                capture_output=True, check=False, timeout=1200)
    except (OSError, subprocess.TimeoutExpired) as error:
        raise DeployError('kubectl indisponível ou tempo limite excedido.') from error
    if result.returncode:
        # stderr do kubectl pode reproduzir um patch de Secret; não o copie para journal/status.
        operation = 'rollout' if 'rollout' in args else args[0]
        raise DeployError(f'kubectl falhou durante {operation}; consulte os eventos do namespace.')
    return result.stdout


def check_existing_secrets(values, run):
    for filename, content in env_helper().kubernetes_contents(values).items():
        short = filename.removesuffix('.env')
        name = {'jwt': 'jwt-secret', 'grafana': 'grafana-admin'}.get(short, short + '-credentials')
        output = run(['-n', NAMESPACE, 'get', 'secret', name, '--ignore-not-found', '-o', 'json'])
        if output.strip():
            try:
                actual = json.loads(output).get('data', {})
                expected = {key: base64.b64encode(value.encode()).decode()
                            for key, value in (line.split('=', 1) for line in content.splitlines())}
                if any(actual.get(key) != value for key, value in expected.items()):
                    raise DeployError('Secret existente diverge de ENV_FILE; nenhuma credencial foi alterada.')
            except (ValueError, AttributeError) as error:
                raise DeployError('Resposta inválida ao conferir Secrets existentes.') from error


def prepare_overlay(directory, values, manifest, public_url, admin_interfaces=False):
    overlay = directory / 'k8s/overlays/aws'
    env_helper().write_kubernetes(overlay / '.secrets', values)
    # Kustomization pai aplica apenas dados validados; não precisa de parser YAML/dependências pip.
    wrapper = directory / 'k8s/overlays/release'
    wrapper.mkdir(mode=0o700)
    document = {
        'apiVersion': 'kustomize.config.k8s.io/v1beta1', 'kind': 'Kustomization',
        'resources': ['../aws'],
        'images': [{'name': ref.split('@')[0], 'digest': ref.split('@')[1]} for ref in manifest['images'].values()],
        'configMapGenerator': [
            {'name': 'usuarios-config', 'namespace': NAMESPACE, 'behavior': 'merge',
             'literals': ['FRONTEND_URL=' + public_url]},
            {'name': 'api-gateway-config', 'namespace': NAMESPACE, 'behavior': 'merge',
             'literals': ['FRONTEND_ORIGIN=' + public_url]},
        ],
    }
    if admin_interfaces:
        # Configuração confiável do host: persiste mesmo ao aplicar bundles anteriores.
        # Não cria Ingress; o Caddy autentica os caminhos antes de acessar os Services.
        grafana = {
            'name': 'grafana',
            'env': [
                {'name': 'GF_SERVER_ROOT_URL', 'value': public_url + '/grafana/'},
                {'name': 'GF_SERVER_SERVE_FROM_SUB_PATH', 'value': 'true'},
            ],
            **{probe: {'httpGet': {'path': '/grafana/api/health'}}
               for probe in ('startupProbe', 'readinessProbe', 'livenessProbe')},
        }
        mailpit = {
            'name': 'mailpit',
            'env': [{'name': 'MP_WEBROOT', 'value': '/mailpit/'}],
            'readinessProbe': {'httpGet': {'path': '/mailpit/readyz'}},
            'livenessProbe': {'httpGet': {'path': '/mailpit/livez'}},
        }
        document['patches'] = [
            {'patch': json.dumps({
                'apiVersion': 'apps/v1', 'kind': 'Deployment',
                'metadata': {'name': container['name'], 'namespace': NAMESPACE},
                'spec': {'template': {'spec': {'containers': [container]}}},
            })} for container in (grafana, mailpit)
        ]
        document['patches'].append({
            'target': {'group': 'apps', 'version': 'v1', 'kind': 'Deployment', 'name': 'prometheus'},
            'patch': json.dumps([
                {'op': 'add', 'path': '/spec/template/spec/containers/0/args/-', 'value': value}
                for value in ('--web.external-url=/prometheus/', '--web.route-prefix=/')
            ]),
        })
    (wrapper / 'kustomization.yaml').write_text(json.dumps(document), encoding='utf-8')
    return wrapper


def reconcile(manifest, payload, config, run=kubectl, smoke=None, bootstrap=False):
    validate_release(manifest, config.repository, 'deploy-' + str(manifest.get('commit', '')))
    parsed_url = urlsplit(config.public_url)
    if (parsed_url.scheme != 'https' or not parsed_url.hostname or parsed_url.username or
            parsed_url.password or parsed_url.path not in ('', '/') or parsed_url.query or parsed_url.fragment):
        raise DeployError('PUBLIC_URL deve ser a origem pública HTTPS.')
    values = read_environment(config.env_file)  # Antes de qualquer mutação, inclusive namespace.
    config.state_dir.mkdir(parents=True, exist_ok=True, mode=0o700)
    previous = config.state_dir / 'release.json'
    try:
        with tempfile.TemporaryDirectory(prefix='release-', dir=config.state_dir) as work:
            extract_bundle(payload, Path(work), manifest['bundle']['sha256'])
            check_existing_secrets(values, run)
            status_file = config.state_dir / 'status.json'
            status = json.loads(status_file.read_text()) if status_file.exists() else {}
            if (previous.is_file() and json.loads(previous.read_text()) == manifest and
                    status.get('status') == 'applied' and status.get('publicUrl') == config.public_url.rstrip('/') and
                    status.get('adminInterfaces', False) is config.admin_interfaces):
                return 'unchanged'
            overlay = prepare_overlay(Path(work), values, manifest, config.public_url.rstrip('/'), config.admin_interfaces)
            rendered = run(['kustomize', str(overlay)])
            if not rendered.strip():
                raise DeployError('Renderização vazia.')
            if bootstrap:
                run(['apply', '-f', '-'], json.dumps({'apiVersion': 'v1', 'kind': 'Namespace',
                                                   'metadata': {'name': NAMESPACE}}))
            run(['-n', NAMESPACE, 'apply', '-f', '-'], rendered)
            for name in ('postgres-administrativa', 'postgres-escolar', 'postgres-usuarios', 'postgres-notificacao', 'kafka'):
                run(['-n', NAMESPACE, 'rollout', 'status', 'statefulset/' + name, '--timeout=600s'])
            for name in (*SERVICES, 'mailpit', 'prometheus', 'grafana'):
                run(['-n', NAMESPACE, 'rollout', 'status', 'deployment/' + name, '--timeout=600s'])
            (smoke or smoke_test)(config.public_url.rstrip('/'))
            private_json(previous, manifest)
            private_json(config.state_dir / 'status.json', {'status': 'applied', 'commit': manifest['commit'],
                         'publicUrl': config.public_url.rstrip('/'), 'adminInterfaces': config.admin_interfaces,
                         'time': int(time.time())})
            return 'applied'
    except Exception:
        private_json(config.state_dir / 'status.json', {'status': 'failed', 'commit': manifest['commit'], 'time': int(time.time())})
        raise


def download(url, limit):
    request = Request(url, headers={'Accept': 'application/vnd.github+json' if 'api.github.com/' in url else 'application/octet-stream',
                                    'User-Agent': 'distrischool-deploy/1'})
    try:
        with urlopen(request, timeout=60) as response:
            data = response.read(limit + 1)
        if len(data) > limit:
            raise DeployError('Download excede o limite permitido.')
        return data
    except (OSError, ValueError) as error:
        raise DeployError('Não foi possível baixar a release pública.') from error


def fetch_release(repository, tag=None):
    if not re.fullmatch(r'[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+', repository):
        raise DeployError('Repositório inválido.')
    if tag and not re.fullmatch(r'deploy-[0-9a-f]{40}', tag):
        raise DeployError('Tag explícita inválida.')
    endpoint = 'tags/' + tag if tag else 'latest'
    try:
        metadata = json.loads(download(f'https://api.github.com/repos/{repository}/releases/{endpoint}', 1024 * 1024))
        actual_tag = metadata['tag_name']
        if metadata.get('draft') is not False or (not tag and metadata.get('prerelease') is not False) or (tag and actual_tag != tag):
            raise DeployError('Release não publicada ou não elegível para aplicação automática.')
        if not re.fullmatch(r'deploy-[0-9a-f]{40}', actual_tag):
            raise DeployError('Tag da release inválida.')
        prefix = f'https://github.com/{repository}/releases/download/{actual_tag}/'
        assets = {item['name']: item['browser_download_url'] for item in metadata['assets']}
        if any(assets.get(name) != prefix + name for name in ('release.json', 'deploy.tar.gz')):
            raise DeployError('Assets obrigatórios não pertencem à release.')
        manifest = json.loads(download(assets['release.json'], 65536))
        validate_release(manifest, repository, actual_tag)
        return manifest, download(manifest['bundle']['url'], MAX_BUNDLE)
    except (KeyError, TypeError, ValueError) as error:
        raise DeployError('Metadados de release inválidos.') from error


def _ws_send(connection, opcode, payload):
    mask = os.urandom(4)
    length = len(payload)
    header = bytes([0x80 | opcode, 0x80 | length]) if length < 126 else bytes([0x80 | opcode, 0x80 | 126]) + struct.pack('!H', length)
    connection.sendall(header + mask + bytes(byte ^ mask[index % 4] for index, byte in enumerate(payload)))


def websocket_smoke(public_url, token):
    url = urlsplit(public_url)
    key = base64.b64encode(os.urandom(16)).decode()
    with socket.create_connection((url.hostname, url.port or 443), timeout=20) as raw:
        with ssl.create_default_context().wrap_socket(raw, server_hostname=url.hostname) as connection:
            connection.sendall((f'GET /ws HTTP/1.1\r\nHost: {url.netloc}\r\nOrigin: {public_url}\r\n'
                                'Upgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\n'
                                f'Sec-WebSocket-Key: {key}\r\nSec-WebSocket-Protocol: v12.stomp\r\n\r\n').encode())
            response = bytearray()
            while b'\r\n\r\n' not in response:
                part = connection.recv(1)
                if not part or len(response) >= 16384:
                    raise DeployError('Handshake WebSocket incompleto.')
                response.extend(part)
            lines = response.decode('latin1').split('\r\n')
            headers = dict(line.lower().split(':', 1) for line in lines[1:] if ':' in line)
            expected = base64.b64encode(hashlib.sha1((key + '258EAFA5-E914-47DA-95CA-C5AB0DC85B11').encode()).digest()).decode()
            # Os valores de cabeçalho não são case insensitive (o accept é base64).
            accept = next((line.split(':', 1)[1].strip() for line in lines if line.lower().startswith('sec-websocket-accept:')), '')
            if not re.match(r'HTTP/1\.[01] 101\b', lines[0]) or accept != expected or headers.get('upgrade', '').strip() != 'websocket':
                raise DeployError('Handshake WebSocket recusado.')
            _ws_send(connection, 1, f'CONNECT\naccept-version:1.2\nhost:{url.hostname}\nAuthorization:Bearer {token}\nheart-beat:0,0\n\n\0'.encode())

            def read_exact(length):
                result = bytearray()
                while len(result) < length:
                    part = connection.recv(length - len(result))
                    if not part:
                        raise DeployError('WebSocket encerrou antes do CONNECTED.')
                    result.extend(part)
                return bytes(result)

            message = bytearray()
            for _ in range(20):
                first, second = read_exact(2)
                opcode, length = first & 15, second & 127
                if second & 128:
                    raise DeployError('Frame WebSocket inválido.')
                if length == 126:
                    length = struct.unpack('!H', read_exact(2))[0]
                elif length == 127:
                    length = struct.unpack('!Q', read_exact(8))[0]
                if length > 65536:
                    raise DeployError('Frame WebSocket excede limite.')
                payload = read_exact(length)
                if opcode == 9:
                    _ws_send(connection, 10, payload)
                    continue
                if opcode == 8:
                    raise DeployError('WebSocket recusou autenticação STOMP.')
                if opcode in (0, 1):
                    message.extend(payload)
                    if len(message) > 65536:
                        raise DeployError('Mensagem WebSocket excede limite.')
                    if b'\0' in message:
                        if not message.lstrip(b'\n\r').startswith(b'CONNECTED\n'):
                            raise DeployError('STOMP não confirmou autenticação.')
                        _ws_send(connection, 1, b'DISCONNECT\n\n\0')
                        _ws_send(connection, 8, struct.pack('!H', 1000))
                        return
            raise DeployError('STOMP não confirmou autenticação.')


def smoke_test(public_url):
    try:
        with urlopen(public_url + '/', timeout=30) as response:
            if response.status != 200 or b'<html' not in response.read(65536).lower():
                raise DeployError('Frontend não respondeu HTML.')
        payload = json.dumps({'email': os.environ.get('SMOKE_EMAIL', 'coordenacao@distrischool.com'),
                              'senha': os.environ.get('SMOKE_PASSWORD', '123456')}).encode()
        request = Request(public_url + '/api/auth/login', data=payload, headers={'Content-Type': 'application/json'})
        with urlopen(request, timeout=30) as response:
            result = json.loads(response.read(65536))
        token = result.get('token')
        if not isinstance(token, str) or not token or '\n' in token or '\r' in token:
            raise DeployError('Login smoke não retornou token válido.')
        websocket_smoke(public_url, token)
    except (OSError, ValueError, TypeError, AttributeError) as error:
        raise DeployError('Smoke HTTP/login/WebSocket falhou; release não marcada como aplicada.') from error


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--repository', default=os.environ.get('REPOSITORY', 'luizvitord/projetocompdist'))
    parser.add_argument('--public-url', default=os.environ.get('PUBLIC_URL'))
    parser.add_argument('--env-file', type=Path, default=Path(os.environ.get('ENV_FILE', '/etc/distrischool/app.env')))
    parser.add_argument('--state-dir', type=Path, default=Path(os.environ.get('STATE_DIR', '/var/lib/distrischool')))
    parser.add_argument('--release-tag', help='Permite prerelease explícita; sem isso usa latest estável.')
    parser.add_argument('--bootstrap', action='store_true', help='Cria namespace usando credencial administrativa inicial.')
    parser.add_argument('--admin-interfaces', action='store_true',
                        default=os.environ.get('ADMIN_INTERFACES', '').lower() == 'true',
                        help='Configura subpaths internos para acesso administrativo autenticado pelo Caddy.')
    args = parser.parse_args()
    if not args.public_url:
        parser.error('PUBLIC_URL ou --public-url é obrigatório.')
    os.umask(0o077)
    config = Config(args.repository, args.public_url, args.env_file, args.state_dir, args.admin_interfaces)
    try:
        read_environment(config.env_file)
        with deployment_lock(config.state_dir):
            manifest, payload = fetch_release(config.repository, args.release_tag)
            result = reconcile(manifest, payload, config, bootstrap=args.bootstrap)
        print(f'Release {manifest["commit"]}: {result}.')
        return 0
    except DeployError as error:
        print(f'Falha: {error}', file=sys.stderr)
    except Exception:
        print('Falha inesperada; release não confirmada. Consulte eventos e estado local.', file=sys.stderr)
    return 1


if __name__ == '__main__':
    sys.exit(main())
