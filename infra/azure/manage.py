#!/usr/bin/env python3
"""Operacao da demo Azure: assinatura pessoal explicita, Free Trial e limite ativo."""
import argparse
import base64
import importlib.util
import io
import json
import os
from pathlib import Path
import re
import secrets
import shlex
import subprocess
import tarfile
import tempfile
import time
from urllib.parse import urlencode, urlparse
import uuid

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
SHARED = HERE.parent / 'aws'
ARM = 'https://management.azure.com'
DEPLOYMENT = 'distrischool'


class AzureCommandError(RuntimeError):
    def __init__(self, message, transient=False):
        super().__init__(message)
        self.transient = transient


def validate_subscription(details, subscription, tenant):
    if details.get('subscriptionId', '').lower() != subscription.lower() or details.get('tenantId', '').lower() != tenant.lower():
        raise ValueError('Subscription/tenant nao correspondem a conta pessoal esperada.')
    policies = details.get('subscriptionPolicies', {})
    if (details.get('state') != 'Enabled' or policies.get('spendingLimit') != 'On'
            or not policies.get('quotaId', '').startswith('FreeTrial_')):
        raise ValueError('Exige Free Trial Enabled com spendingLimit On. Nenhum upgrade sera feito.')


def validate_capacity(sku, usages):
    caps = {item['name']: item['value'] for item in sku.get('capabilities', [])}
    cpus = int(caps.get('vCPUs', 0))
    if cpus < 2 or float(caps.get('MemoryGB', 0)) < 8 or caps.get('CpuArchitectureType') != 'x64':
        raise ValueError('Cada VM exige x64, pelo menos 2 vCPUs e 8 GiB; nao reduzimos a aplicacao automaticamente.')
    # Nao usamos zonas. Restricao apenas de uma zona nao impede VM regional.
    if any(item.get('type') != 'Zone' for item in sku.get('restrictions', [])):
        raise ValueError('SKU restrito para esta assinatura/regiao.')
    quotas = {item['name']['value'].lower(): item for item in usages}
    for name in ('cores', sku.get('family', '')):
        quota = quotas.get(name.lower())
        if not quota or int(quota['limit']) - int(quota['currentValue']) < 2 * cpus:
            raise ValueError('Quota insuficiente ou desconhecida para duas VMs: ' + name)


def validate_group(group, subscription):
    tags = group.get('tags', {})
    if (tags.get('Project') != 'distrischool-demo'
            or tags.get('ManagedBy') != 'distrischool-azure-cli'
            or tags.get('Subscription', '').lower() != subscription.lower()):
        raise ValueError('Resource group nao pertence a esta implantacao; operacao recusada.')


def command_payload(script, protected, location, timeout=2400):
    return {'location': location, 'properties': {
        'source': {'script': script}, 'asyncExecution': False,
        'timeoutInSeconds': timeout, 'treatFailureAsDeploymentFailure': True,
        'protectedParameters': [{'name': name, 'value': value} for name, value in protected.items()]}}


def command_result(response):
    props = response.get('properties', {})
    view = props.get('instanceView', {})
    state = view.get('executionState')
    if state == 'Succeeded' and view.get('exitCode') == 0:
        return view.get('output', '')
    if state in ('Failed', 'TimedOut', 'Canceled') or props.get('provisioningState') in ('Failed', 'Canceled'):
        raise RuntimeError('Run Command falhou; consulte o instanceView do comando indicado, sem divulgar segredos.')
    if state == 'Succeeded' and view.get('exitCode') is not None:
        raise RuntimeError('Run Command terminou com exitCode diferente de zero.')
    return None


def private_write(path, content):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
    descriptor = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, 'w', encoding='utf-8') as stream:
        stream.write(content)


def load_env(path):
    spec = importlib.util.spec_from_file_location('configurar_env', REPO / 'scripts/configurar-env.py')
    helper = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(helper)
    helper.read_env(Path(path))
    return Path(path).read_text(encoding='utf-8')


class Azure:
    def __init__(self, args):
        self.args = args
        self.env = {key: value for key, value in os.environ.items() if not key.startswith('AZURE_')}
        config = Path(args.config_dir).resolve()
        config.mkdir(parents=True, exist_ok=True, mode=0o700)
        self.env.update(AZURE_CONFIG_DIR=str(config), AZURE_CORE_COLLECT_TELEMETRY='no',
                        AZURE_EXTENSION_USE_DYNAMIC_INSTALL='no')
        self.state = REPO / '.azure-state' / args.subscription / args.group

    def call(self, *command, private=False):
        result = subprocess.run([self.args.az_cli, *command, '--subscription', self.args.subscription,
                                 '--only-show-errors', '--output', 'json'],
                                env=self.env, capture_output=True, text=True)
        if result.returncode:
            detail = 'Resposta privada omitida; consulte o estado do comando.' if private else result.stderr.strip()[-3000:]
            # Classificacao local; nunca propaga traceback/payload privado para a mensagem.
            transient = any(marker in result.stderr for marker in (
                'ConnectionResetError', 'Connection reset by peer', 'Connection aborted',
                'ReadTimeout', 'ConnectTimeout', 'RemoteDisconnected'))
            operation = ' '.join(command[:2])
            if command[:2] == ('rest', '--method'):
                operation = 'rest ' + command[2]
            raise AzureCommandError('Azure ' + operation + ': ' + detail, transient=transient)
        return json.loads(result.stdout) if result.stdout.strip() else None

    def rest(self, method, path, payload=None, private=False):
        command = ['rest', '--method', method, '--url', ARM + path]
        if payload is None:
            return self.call(*command, private=private)
        descriptor, filename = tempfile.mkstemp(suffix='.json')
        try:
            with os.fdopen(descriptor, 'w', encoding='utf-8') as stream:
                json.dump(payload, stream)
            return self.call(*command, '--body', '@' + filename, private=private)
        finally:
            Path(filename).unlink(missing_ok=True)

    def identity(self, require_trial=True):
        account = self.call('account', 'show')
        if (account.get('id', '').lower() != self.args.subscription.lower()
                or account.get('tenantId', '').lower() != self.args.tenant.lower()
                or account.get('environmentName') != 'AzureCloud'):
            raise ValueError('Login nao corresponde a subscription/tenant pessoal na Azure publica.')
        details = self.rest('get', f'/subscriptions/{self.args.subscription}?api-version=2022-12-01')
        if require_trial:
            validate_subscription(details, self.args.subscription, self.args.tenant)
        return details

    def group(self):
        if not self.call('group', 'exists', '--name', self.args.group):
            return None
        group = self.call('group', 'show', '--name', self.args.group)
        validate_group(group, self.args.subscription)
        return group

    def outputs(self):
        group = self.group()
        if not group:
            raise ValueError('Resource group ainda nao existe.')
        response = self.call('deployment', 'group', 'show', '--resource-group', self.args.group, '--name', DEPLOYMENT)
        props = response['properties']
        if props.get('provisioningState') != 'Succeeded':
            raise ValueError('Implantacao ARM ainda nao concluiu. Consulte deployment group show.')
        return {key: value['value'] for key, value in props['outputs'].items()}

    def capacity(self):
        provider = self.call('provider', 'show', '--namespace', 'Microsoft.Compute')
        if provider.get('registrationState') not in ('Registered', 'Registering'):
            raise ValueError('Microsoft.Compute ainda nao registrado. Registre o provedor na assinatura e repita check.')
        prefix = f'/subscriptions/{self.args.subscription}/providers/Microsoft.Compute/'
        path = prefix + 'skus?' + urlencode({'api-version': '2021-07-01', '$filter': "location eq '" + self.args.location + "'"})
        matches = []
        while path:
            response = self.rest('get', path)
            matches.extend(item for item in response.get('value', [])
                           if item.get('resourceType') == 'virtualMachines' and item.get('name') == self.args.vm_size)
            next_link = response.get('nextLink')
            if next_link and not next_link.startswith(ARM + prefix):
                raise ValueError('Paginacao do catalogo fora da assinatura esperada.')
            path = next_link.removeprefix(ARM) if next_link else None
        if len(matches) != 1:
            raise ValueError('SKU nao encontrado nesta regiao.')
        usage = self.rest('get', prefix + f'locations/{self.args.location}/usages?api-version=2024-11-01')['value']
        validate_capacity(matches[0], usage)
        return {'location': self.args.location, 'vmSize': self.args.vm_size,
                'nodes': 2, 'family': matches[0]['family'], 'capacityAvailable': 'confirmada somente ao criar'}

    def run(self, vm_id, script, protected=None, timeout=2400):
        name = 'distrischool-' + uuid.uuid4().hex[:12]
        path = vm_id + '/runCommands/' + name
        group = self.group()
        payload = command_payload(script, protected or {}, group['location'], timeout)
        print('Run Command: ' + name, flush=True)
        # Um nome novo evita aceitar instanceView antigo. Nunca repetir um PUT no polling.
        self.rest('put', path + '?api-version=2025-04-01', payload, private=True)
        deadline = time.monotonic() + timeout + 180
        failed_polls = 0
        while time.monotonic() < deadline:
            time.sleep(10)
            try:
                response = self.rest('get', path + '?api-version=2025-04-01&$expand=instanceView', private=True)
            except AzureCommandError as error:
                if not error.transient:
                    raise
                failed_polls += 1
                if failed_polls >= 3:
                    raise RuntimeError('GET do Run Command falhou tres vezes: ' + name
                                       + '. A execucao pode continuar; consulte-a antes de repetir install.') from None
                print('GET do Run Command temporariamente indisponivel; repetindo somente consulta: ' + name, flush=True)
                continue
            failed_polls = 0
            result = command_result(response)
            if result is not None:
                self.cleanup_command(path, name, response)
                return result
        raise TimeoutError('Run Command ainda pendente: ' + name + '. Consulte-o antes de repetir install.')

    def cleanup_command(self, path, name, response):
        # ExecutionState confirma o script; ProvisioningState confirma o recurso ARM.
        # Aguarda o segundo antes de DELETE, sem executar novamente o script concluido.
        deadline = time.monotonic() + 180
        warning = ('Aviso: execucao concluida; limpeza do Run Command pendente: ' + name
                   + '. Consulte o recurso; nao repita install por causa da limpeza.')
        while response.get('properties', {}).get('provisioningState') != 'Succeeded':
            if (response.get('properties', {}).get('provisioningState') in ('Failed', 'Canceled')
                    or time.monotonic() >= deadline):
                print(warning, flush=True)
                return
            time.sleep(10)
            try:
                response = self.rest('get', path + '?api-version=2025-04-01&$expand=instanceView', private=True)
            except (RuntimeError, OSError, ValueError, subprocess.SubprocessError):
                print(warning, flush=True)
                return
            command_result(response)  # Uma falha de execucao nunca vira aviso de limpeza.
        try:
            self.rest('delete', path + '?api-version=2025-04-01', private=True)
        except (RuntimeError, OSError, ValueError, subprocess.SubprocessError):
            print(warning, flush=True)


def provision(client, args):
    if client.group():
        raise ValueError('Grupo ja existe. Use status/install; provision nao substitui recursos.')
    load_env(args.env_file)
    for namespace in ('Microsoft.Compute', 'Microsoft.Network'):
        status = client.call('provider', 'show', '--namespace', namespace)
        if status.get('registrationState') not in ('Registered', 'Registering'):
            print('Registrando provedor ' + namespace, flush=True)
            client.call('provider', 'register', '--namespace', namespace)
    print(json.dumps(client.capacity()), flush=True)
    client.state.mkdir(parents=True, exist_ok=True, mode=0o700)
    key = client.state / 'admin'
    if not key.with_suffix('.pub').exists():
        subprocess.run(['ssh-keygen', '-q', '-t', 'ed25519', '-N', '', '-f', str(key)], check=True,
                       stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
    images = client.call('vm', 'image', 'list', '--location', args.location, '--publisher', 'Canonical',
                         '--offer', 'ubuntu-24_04-lts', '--sku', 'server', '--all')
    candidates = [item for item in images if item.get('sku') == 'server' and re.fullmatch(r'[0-9.]+', item.get('version', ''))]
    if not candidates:
        raise ValueError('Imagem Ubuntu 24.04 x64 nao encontrada; nenhuma VM foi criada.')
    version = max(candidates, key=lambda item: tuple(map(int, item['version'].split('.'))))['version']
    params = {'vmSize': args.vm_size, 'imageVersion': version,
              'adminPublicKey': key.with_suffix('.pub').read_text().strip(),
              'dnsLabel': 'distrischool-' + secrets.token_hex(5)}
    parameter_file = client.state / ('parameters-' + uuid.uuid4().hex[:8] + '.json')
    private_write(parameter_file, json.dumps({key: {'value': value} for key, value in params.items()}, indent=2))
    client.call('group', 'create', '--name', args.group, '--location', args.location, '--tags',
                'Project=distrischool-demo', 'ManagedBy=distrischool-azure-cli', 'Subscription=' + args.subscription)
    command = ['--resource-group', args.group, '--name', DEPLOYMENT,
               '--template-file', str(HERE / 'template.json'), '--parameters', '@' + str(parameter_file)]
    print('Validando ARM na Azure...', flush=True)
    client.call('deployment', 'group', 'validate', *command)
    print('Criando duas VMs e a rede dedicada...', flush=True)
    client.call('deployment', 'group', 'create', *command)
    print(json.dumps(client.outputs(), indent=2))


def install_script(public_url, tag):
    artifact = io.BytesIO()
    with tarfile.open(fileobj=artifact, mode='w:gz') as archive:
        for name in ('deploy.py', 'bootstrap-app.sh', 'distrischool-deploy.service', 'distrischool-deploy.timer'):
            archive.add(SHARED / name, arcname=name)
        archive.add(REPO / 'scripts/configurar-env.py', arcname='configurar-env.py')
    encoded = base64.b64encode(artifact.getvalue()).decode()
    return ("#!/bin/bash\nset -eu\numask 077\ninstall -d -m 755 /opt/distrischool\n"
            + "printf '%s' '" + encoded + "' | base64 -d | tar xz -C /opt/distrischool\n"
            + "python3 - <<'PY'\n"
            + "import base64,os,pathlib\n"
            + "value=base64.b64decode(os.environ.pop('APP_ENV_B64'),validate=True)\n"
            + "path=pathlib.Path('/etc/distrischool/app.env')\n"
            + "path.parent.mkdir(mode=0o750,exist_ok=True)\n"
            + "if path.exists():\n"
            + "    if path.read_bytes().strip()!=value.strip():raise SystemExit('Segredos remotos divergentes; arquivo preservado.')\n"
            + "else:\n"
            + "    fd=os.open(path,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600)\n"
            + "    with os.fdopen(fd,'wb') as stream:stream.write(value)\n"
            + "PY\nunset APP_ENV_B64\n"
            + 'export PUBLIC_URL=' + shlex.quote(public_url) + '\n'
            + 'export RELEASE_TAG=' + shlex.quote(tag) + '\n'
            + 'bash /opt/distrischool/bootstrap-app.sh\n')


def install(client, args):
    if not re.fullmatch(r'deploy-[0-9a-f]{40}', args.release_tag or ''):
        raise ValueError('install exige --release-tag deploy-<SHA completo aprovado>.')
    content = load_env(args.env_file)
    outputs = client.outputs()
    public_url = outputs['publicUrl']
    parsed = urlparse(public_url)
    if (parsed.scheme != 'https' or not parsed.hostname or not parsed.hostname.endswith('.cloudapp.azure.com')
            or parsed.path not in ('', '/') or parsed.netloc != parsed.hostname or parsed.query or parsed.fragment):
        raise ValueError('URL ARM nao corresponde ao FQDN HTTPS da Public IP Azure.')
    token_path = client.state / 'join-token'
    if not token_path.exists():
        private_write(token_path, secrets.token_hex(32))
    protected = {'K3S_TOKEN_B64': base64.b64encode(token_path.read_bytes()).decode()}
    bootstrap = (HERE / 'bootstrap-node.sh').read_text()
    for role in ('server', 'worker'):
        script = ('#!/bin/bash\nexport NODE_ROLE=' + role + '\nexport PUBLIC_HOST='
                  + shlex.quote(parsed.hostname) + '\n' + bootstrap)
        print('Preparando K3s ' + role, flush=True)
        print(client.run(outputs[role + 'Id'], script, protected), flush=True)
    print('Instalando release aprovada...', flush=True)
    app_protected = {'APP_ENV_B64': base64.b64encode(content.encode()).decode()}
    print(client.run(outputs['serverId'], install_script(public_url, args.release_tag), app_protected, timeout=3600))
    print('URL validada pelo smoke: ' + public_url)


def admin_access_script(public_url):
    artifact = io.BytesIO()
    with tarfile.open(fileobj=artifact, mode='w:gz') as archive:
        archive.add(HERE / 'admin-access.py', arcname='admin-access.py')
        archive.add(SHARED / 'deploy.py', arcname='deploy.py')
    encoded = base64.b64encode(artifact.getvalue()).decode()
    return ("#!/bin/bash\nset -eu\numask 077\nwork=$(mktemp -d)\ntrap 'rm -rf \"$work\"' EXIT\n"
            + "printf '%s' '" + encoded + "' | base64 -d | tar xz -C \"$work\"\n"
            + 'python3 "$work/admin-access.py" --deploy-source "$work/deploy.py" --public-url '
            + shlex.quote(public_url) + '\n')


def admin_access(client):
    outputs = client.outputs()
    # Aguarda deploy anterior (1200s), reconcilia (2400s) e reserva tempo para restaurar timer/config.
    print(client.run(outputs['serverId'], admin_access_script(outputs['publicUrl']), timeout=4200))


def status(client):
    group = client.group()
    if not group:
        print('Resource group ausente.')
        return
    vms = client.call('vm', 'list', '--resource-group', client.args.group, '--show-details')
    print(json.dumps([{'name': vm['name'], 'state': vm.get('powerState'), 'size': vm['hardwareProfile']['vmSize']}
                      for vm in vms], indent=2))
    deployments = client.call('deployment', 'group', 'list', '--resource-group', client.args.group)
    for item in deployments:
        print(item['name'], item['properties']['provisioningState'])
    if any(item['name'] == DEPLOYMENT and item['properties']['provisioningState'] == 'Succeeded' for item in deployments):
        print(json.dumps(client.outputs(), indent=2))


def power(client, args, start):
    if not client.group():
        raise ValueError('Resource group ainda nao existe.')
    if start:
        client.outputs()
    # Uma criacao parcial pode deixar uma VM cobrando mesmo com o ARM Failed.
    vms = client.call('vm', 'list', '--resource-group', args.group)
    names = {vm['name'] for vm in vms}
    if not names.issubset({'distrischool-server', 'distrischool-worker'}):
        raise ValueError('Grupo contem VMs externas a esta demo; operacao recusada.')
    for name in sorted(names):
        client.call('vm', 'start' if start else 'deallocate', '--resource-group', args.group, '--name', name)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=['check', 'provision', 'status', 'install', 'admin-access', 'start', 'stop', 'delete'])
    parser.add_argument('--subscription', required=True)
    parser.add_argument('--tenant', required=True)
    parser.add_argument('--config-dir', default=str(REPO / '.azure-state/cli'))
    parser.add_argument('--az-cli', default='az')
    parser.add_argument('--location', default='eastus2')
    parser.add_argument('--vm-size', default='Standard_D2s_v5')
    parser.add_argument('--group', default='distrischool-demo')
    parser.add_argument('--env-file', default='.env.azure')
    parser.add_argument('--release-tag')
    parser.add_argument('--confirm-delete', action='store_true')
    args = parser.parse_args()
    for value in (args.subscription, args.tenant):
        try:
            uuid.UUID(value)
        except ValueError:
            parser.error('Subscription e tenant devem ser UUIDs completos.')
    args.subscription = str(uuid.UUID(args.subscription))
    args.tenant = str(uuid.UUID(args.tenant))
    if not re.fullmatch(r'distrischool-demo(?:-[a-z0-9-]{1,32})?', args.group):
        parser.error('Use grupo dedicado distrischool-demo ou distrischool-demo-<sufixo>.')
    client = Azure(args)
    details = client.identity(require_trial=args.action in ('check', 'provision', 'install', 'admin-access', 'start'))
    if args.action == 'check':
        print(json.dumps({'subscription': details['subscriptionId'], 'state': details['state'],
                          'policies': details['subscriptionPolicies'], 'capacity': client.capacity()}, indent=2))
    elif args.action == 'provision':
        provision(client, args)
    elif args.action == 'status':
        status(client)
    elif args.action == 'install':
        install(client, args)
    elif args.action == 'admin-access':
        admin_access(client)
    elif args.action in ('start', 'stop'):
        power(client, args, start=args.action == 'start')
        status(client)
    elif args.action == 'delete':
        if not args.confirm_delete:
            parser.error('delete destroi dados; exige --confirm-delete.')
        if client.group():
            client.call('group', 'delete', '--name', args.group, '--yes')
            if client.group():
                raise RuntimeError('Exclusao do grupo ainda nao confirmada.')
        print('Resource group removido/ausente. Arquivos privados locais foram preservados.')


if __name__ == '__main__':
    try:
        main()
    except (ValueError, RuntimeError, OSError, subprocess.SubprocessError, TimeoutError) as error:
        raise SystemExit(str(error))
