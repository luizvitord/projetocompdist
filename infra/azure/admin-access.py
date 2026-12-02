#!/usr/bin/env python3
"""Publica as interfaces administrativas pelo Caddy existente, sem novos recursos."""
import argparse
import fcntl
import importlib.util
import ipaddress
import json
import os
from pathlib import Path
import pwd
import grp
import re
import signal
import subprocess
import tempfile
import time
from urllib.parse import urlsplit

PORTS = {'grafana': 3000, 'prometheus': 9090, 'mailpit': 8025}


def render_routes(services, password_hash):
    if set(services) != set(PORTS) or not re.fullmatch(r'\$2[aby]\$[0-9]{2}\$[./A-Za-z0-9]{53}', password_hash):
        raise ValueError('Services ou hash bcrypt invalidos.')
    blocks = []
    for name, address in services.items():
        host, port = address.split(':')
        if not ipaddress.IPv4Address(host).is_private or not port.isdecimal() or not 1 <= int(port) <= 65535:
            raise ValueError('Upstream deve ser um IPv4 privado e porta valida.')
        strip = f'            uri strip_prefix /{name}\n' if name == 'prometheus' else ''
        blocks.append(f'''    @{name} path /{name} /{name}/*
    handle @{name} {{
        route {{
            basic_auth {{
                admin {password_hash}
            }}
            redir /{name} /{name}/ 308
{strip}            reverse_proxy {address} {{
                header_up -Authorization
            }}
        }}
    }}
''')
    return '\n'.join(blocks)


def caddyfile(public_url):
    parsed = urlsplit(public_url)
    if (parsed.scheme != 'https' or parsed.netloc != parsed.hostname or
            not re.fullmatch(r'[a-z0-9.-]+\.cloudapp\.azure\.com', parsed.hostname or '') or
            parsed.path not in ('', '/') or parsed.query or parsed.fragment):
        raise ValueError('URL deve ser a origem HTTPS Azure da demonstracao.')
    return f'''{parsed.hostname} {{
    import /etc/caddy/admin-routes/*.caddy
    handle {{
        reverse_proxy 10.70.1.4:30880
    }}
}}
'''


def run(command, **kwargs):
    # Erros de subprocess podem incluir hash/configuracao. Nao os copie para ARM/journal.
    timeout = kwargs.pop('timeout', 120)
    value = kwargs.pop('input', None)
    with subprocess.Popen(command, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, text=True, start_new_session=True, **kwargs) as process:
        try:
            output, _ = process.communicate(value, timeout=timeout)
        except subprocess.TimeoutExpired:
            os.killpg(process.pid, signal.SIGKILL)
            process.communicate()
            raise RuntimeError('Tempo limite do comando administrativo: ' + Path(command[0]).name) from None
    if process.returncode:
        raise RuntimeError('Comando administrativo falhou: ' + Path(command[0]).name)
    return output


def atomic_write(path, content, mode, owner, group):
    fd, temporary = tempfile.mkstemp(prefix='.pending-', dir=path.parent)
    try:
        with os.fdopen(fd, 'w') as stream:
            stream.write(content)
            stream.flush()
            os.fsync(stream.fileno())
        os.chmod(temporary, mode)
        os.chown(temporary, pwd.getpwnam(owner).pw_uid, grp.getgrnam(group).gr_gid)
        os.replace(temporary, path)
    finally:
        Path(temporary).unlink(missing_ok=True)


def confirmed_commit(status):
    commit = status.get('commit', '')
    applied = status.get('status') == 'applied'
    recovered = (status.get('status') == 'rolled_back' and status.get('rollback') == 'succeeded'
                 and status.get('activeCommit') == commit)
    if not (applied or recovered) or not re.fullmatch('[0-9a-f]{40}', commit):
        raise ValueError('Confirme uma release aplicada ou recuperada antes de habilitar as interfaces.')
    return commit


def enable(public_url, deploy_source):
    main_content = caddyfile(public_url)
    env_path = Path('/etc/distrischool/deploy.env')
    settings = dict(line.split('=', 1) for line in env_path.read_text().splitlines() if line and not line.startswith('#'))
    if settings.get('PUBLIC_URL', '').rstrip('/') != public_url.rstrip('/'):
        raise ValueError('PUBLIC_URL remota diverge do recurso Azure.')
    status = json.loads(Path('/var/lib/distrischool/status.json').read_text())
    confirmed_commit(status)
    spec = importlib.util.spec_from_file_location('configurar_env', '/opt/distrischool/configurar-env.py')
    helper = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(helper)
    password = helper.read_env(Path('/etc/distrischool/app.env'))['GRAFANA_ADMIN_PASSWORD']
    hashed = run(['/usr/local/bin/caddy', 'hash-password'], input=password).strip()
    services = {}
    for name, port in PORTS.items():
        service = json.loads(run(['/usr/local/bin/kubectl', '-n', 'distrischool', 'get', 'service', name, '-o', 'json']))
        if service['spec']['type'] != 'ClusterIP' or port not in [item['port'] for item in service['spec']['ports']]:
            raise ValueError('Service interno inesperado: ' + name)
        services[name] = service['spec']['clusterIP'] + ':' + str(port)
    routes = render_routes(services, hashed)
    main = Path('/etc/caddy/Caddyfile')
    fragment = Path('/etc/caddy/admin-routes/interfaces.caddy')
    previous_main = main.read_text()
    previous_fragment = fragment.read_text() if fragment.exists() else None
    timer_active = subprocess.run(['systemctl', 'is-active', '--quiet', 'distrischool-deploy.timer']).returncode == 0
    run(['systemctl', 'stop', 'distrischool-deploy.timer'])
    published = False
    reload_attempted = False
    try:
        # Nao interrompe uma atualizacao existente; o lock normal do reconciliador tambem protege o apply.
        deadline = time.monotonic() + 1200
        while run(['systemctl', 'show', 'distrischool-deploy.service', '--property=ActiveState', '--value']).strip() in ('active', 'activating', 'deactivating'):
            if time.monotonic() > deadline:
                raise RuntimeError('Deploy em andamento; repita admin-access depois de concluir.')
            time.sleep(2)
        # Rele o commit depois de aguardar o timer, para nao voltar a uma versao anterior.
        status = json.loads(Path('/var/lib/distrischool/status.json').read_text())
        confirmed_commit(status)
        fragment.parent.mkdir(exist_ok=True)
        os.chmod(fragment.parent, 0o750)
        os.chown(fragment.parent, 0, grp.getgrnam('caddy').gr_gid)
        atomic_write(fragment, routes, 0o640, 'root', 'caddy')
        print('Validando rotas autenticadas e permissoes do Caddy...', flush=True)
        # A validacao usa as mesmas permissoes do servico Caddy; o site ativo ainda nao muda.
        pending = Path('/etc/caddy/Caddyfile.pending')
        atomic_write(pending, main_content, 0o644, 'root', 'root')
        try:
            run(['runuser', '-u', 'caddy', '--', 'env', 'XDG_DATA_HOME=/var/lib/caddy/data',
                 'XDG_CONFIG_HOME=/var/lib/caddy/config', '/usr/local/bin/caddy', 'validate',
                 '--config', str(pending), '--adapter', 'caddyfile'])
        finally:
            pending.unlink(missing_ok=True)
        # Codigo confiavel instalado via Run Command; os bundles do CI continuam contendo apenas dados.
        atomic_write(Path('/opt/distrischool/deploy.py'), deploy_source.read_text(), 0o755, 'root', 'root')
        settings['ADMIN_INTERFACES'] = 'true'
        atomic_write(env_path, ''.join(f'{key}={value}\n' for key, value in settings.items()), 0o600, 'distrischool', 'distrischool')
        print('Aplicando subpaths na release instalada; aguardando rollouts e smoke...', flush=True)
        run(['runuser', '-u', 'distrischool', '--', 'env', *[f'{key}={value}' for key, value in settings.items()],
             'PYTHONDONTWRITEBYTECODE=1', '/usr/bin/python3', '/opt/distrischool/deploy.py',
             '--release-tag', 'deploy-' + status['commit'], '--retry-failed'], timeout=2400)
        atomic_write(main, main_content, 0o644, 'root', 'root')
        reload_attempted = True
        print('Recarregando Caddy...', flush=True)
        run(['systemctl', 'reload', 'caddy'])
        published = True
        print('Interfaces habilitadas: /grafana/ /prometheus/ /mailpit/; usuario admin; senha GRAFANA_ADMIN_PASSWORD.')
    finally:
        try:
            if not published:
                atomic_write(main, previous_main, 0o644, 'root', 'root')
                if previous_fragment is None:
                    fragment.unlink(missing_ok=True)
                else:
                    atomic_write(fragment, previous_fragment, 0o640, 'root', 'caddy')
                if reload_attempted:
                    run(['systemctl', 'reload', 'caddy'])
        finally:
            if timer_active:
                run(['systemctl', 'start', 'distrischool-deploy.timer'])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--public-url', required=True)
    parser.add_argument('--deploy-source', type=Path, required=True)
    args = parser.parse_args()
    if os.geteuid() != 0:
        parser.error('Execute via Azure Managed Run Command como root.')
    with open('/run/distrischool-admin.lock', 'w') as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        enable(args.public_url, args.deploy_source)


if __name__ == '__main__':
    try:
        main()
    except (ValueError, RuntimeError, OSError, subprocess.SubprocessError):
        raise SystemExit('Acesso administrativo nao confirmado; confira estado dos pods/Caddy e repita admin-access. Segredos omitidos.') from None
