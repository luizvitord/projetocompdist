#!/usr/bin/env python3
"""Operacao da demo AWS. Requer perfil explicito e nunca altera o plano da conta."""
import argparse
import base64
import importlib.util
import io
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import tarfile
import tempfile
import time

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]


def validate_account(identity, expected):
    if identity.get('Account') != expected:
        raise ValueError('A conta autenticada nao corresponde a conta pessoal esperada.')


def validate_plan(plan):
    if plan.get('accountPlanType') != 'FREE' or plan.get('accountPlanStatus') != 'ACTIVE':
        raise ValueError('Provisionamento exige conta FREE/ACTIVE; nenhum upgrade sera feito.')
    amount = float(plan.get('accountPlanRemainingCredits', {}).get('amount', 0))
    if amount <= 0:
        raise ValueError('Conta sem saldo de creditos.')
    return amount


def validate_release_tag(tag):
    if not re.fullmatch(r'deploy-[0-9a-f]{40}', tag):
        raise ValueError('Informe a tag completa deploy-<SHA de 40 caracteres>.')
    return tag


def private_env(path):
    path = Path(path).resolve()
    if not path.is_file():
        raise FileNotFoundError('Arquivo .env ausente; execute scripts/configurar-env.py primeiro.')
    spec = importlib.util.spec_from_file_location('configurar_env', REPO / 'scripts/configurar-env.py')
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    module.read_env(path)
    return path.read_text()


def app_env_command(parameter, region):
    return ('umask 077\nmkdir -p /etc/distrischool\n'
            'aws ssm get-parameter --region ' + shlex.quote(region) + ' --name ' + shlex.quote(parameter)
            + ' --with-decryption --query Parameter.Value --output text > /etc/distrischool/app.env\n'
            'chmod 600 /etc/distrischool/app.env\n')


class Aws:
    def __init__(self, args):
        self.args = args
        self.env = os.environ.copy()
        for key in ('AWS_ACCESS_KEY_ID', 'AWS_SECRET_ACCESS_KEY', 'AWS_SESSION_TOKEN', 'AWS_PROFILE', 'AWS_DEFAULT_PROFILE'):
            self.env.pop(key, None)
        self.env.update(AWS_PAGER='', AWS_EC2_METADATA_DISABLED='true')

    def call(self, *command, region=None, optional=False):
        result = subprocess.run([self.args.aws_cli, *command, '--profile', self.args.profile,
                                 '--region', region or self.args.region, '--output', 'json'],
                                env=self.env, text=True, capture_output=True)
        if result.returncode:
            if optional and ('does not exist' in result.stderr or 'ParameterNotFound' in result.stderr):
                return None
            raise RuntimeError(f'AWS {command[0]} {command[1]}: {result.stderr.strip()}')
        return json.loads(result.stdout) if result.stdout.strip() else {}

    def identity(self):
        identity = self.call('sts', 'get-caller-identity')
        validate_account(identity, self.args.account_id)
        return identity

    def free_plan(self):
        plan = self.call('freetier', 'get-account-plan-state', region='us-east-1')
        validate_plan(plan)
        return plan

    def stack(self):
        result = self.call('cloudformation', 'describe-stacks', '--stack-name', self.args.stack, optional=True)
        return result['Stacks'][0] if result else None

    def outputs(self):
        stack = self.stack()
        if not stack:
            raise ValueError('Stack ainda nao existe.')
        if stack['StackStatus'] not in ('CREATE_COMPLETE', 'UPDATE_COMPLETE'):
            raise ValueError('Stack ainda nao esta pronta: ' + stack['StackStatus'])
        return {item['OutputKey']: item['OutputValue'] for item in stack.get('Outputs', [])}

    def put_env(self, content):
        name = f'/{self.args.stack}/app-env'
        previous = self.call('ssm', 'get-parameter', '--name', name, '--with-decryption', optional=True)
        if previous:
            if previous['Parameter']['Value'].rstrip() != content.rstrip():
                raise ValueError('Segredos remotos diferentes do .env; nao serao sobrescritos.')
            return
        payload = {'Name': name, 'Description': 'DistriSchool app environment',
                   'Value': content, 'Type': 'SecureString', 'Tier': 'Standard',
                   'Tags': [{'Key': 'Project', 'Value': 'distrischool-demo'}]}
        # O valor fica em arquivo temporario privado, nao em argumentos nem logs.
        descriptor, filename = tempfile.mkstemp(suffix='.json')
        try:
            with os.fdopen(descriptor, 'w') as stream:
                json.dump(payload, stream)
            self.call('ssm', 'put-parameter', '--cli-input-json', 'file://' + filename)
        finally:
            Path(filename).unlink(missing_ok=True)

    def run(self, instance, script, timeout=1800):
        response = self.call('ssm', 'send-command', '--instance-ids', instance,
                             '--document-name', 'AWS-RunShellScript', '--parameters',
                             json.dumps({'commands': [script], 'executionTimeout': [str(timeout)]}))
        command = response['Command']['CommandId']
        print('Comando SSM iniciado: ' + command, flush=True)
        deadline = time.monotonic() + timeout + 60
        while time.monotonic() < deadline:
            time.sleep(5)
            try:
                result = self.call('ssm', 'get-command-invocation', '--command-id', command, '--instance-id', instance)
            except RuntimeError as error:
                if 'InvocationDoesNotExist' in str(error):
                    continue  # SSM e eventualmente consistente; nao reenviar o bootstrap.
                raise
            if result['Status'] in ('Pending', 'InProgress', 'Delayed'):
                continue
            if result['Status'] != 'Success':
                raise RuntimeError('Comando SSM falhou: ' + result.get('StandardErrorContent', '')[-3000:]
                                   + '\n' + result.get('StandardOutputContent', '')[-3000:])
            return result.get('StandardOutputContent', '')
        raise TimeoutError('Comando SSM ainda nao terminou: ' + command)


def provision(aws, args):
    aws.free_plan()
    content = private_env(args.env_file)
    if aws.stack():
        raise ValueError('Stack ja existe. Use status/install; provision nao substitui recursos existentes.')
    vpcs = aws.call('ec2', 'describe-vpcs', '--filters', 'Name=is-default,Values=true')['Vpcs']
    if not vpcs:
        raise ValueError('VPC padrao ausente; nao sera criada infraestrutura alternativa automaticamente.')
    vpc = vpcs[0]['VpcId']
    subnets = aws.call('ec2', 'describe-subnets', '--filters', 'Name=vpc-id,Values=' + vpc)['Subnets']
    public = sorted((subnet for subnet in subnets if subnet['MapPublicIpOnLaunch']), key=lambda x: x['AvailabilityZone'])
    if not public:
        raise ValueError('Nenhuma subnet publica na VPC padrao.')
    ami = aws.call('ssm', 'get-parameter', '--name', '/aws/service/ami-amazon-linux-latest/al2023-ami-kernel-default-x86_64')['Parameter']['Value']
    prefix = aws.call('ec2', 'describe-managed-prefix-lists', '--filters', 'Name=prefix-list-name,Values=com.amazonaws.global.cloudfront.origin-facing')['PrefixLists'][0]['PrefixListId']
    params = {'VpcId': vpc, 'SubnetId': public[0]['SubnetId'], 'AmiId': ami, 'CloudFrontPrefixListId': prefix}
    template = 'file://' + str(HERE / 'template.yaml')
    aws.call('cloudformation', 'validate-template', '--template-body', template)
    aws.put_env(content)
    result = aws.call('cloudformation', 'create-stack', '--stack-name', args.stack,
                      '--template-body', template, '--capabilities', 'CAPABILITY_IAM',
                      '--parameters', json.dumps([{'ParameterKey': k, 'ParameterValue': v} for k, v in params.items()]),
                      '--tags', 'Key=Project,Value=distrischool-demo', '--on-failure', 'ROLLBACK')
    print(json.dumps(result))


def status(aws):
    stack = aws.stack()
    print(json.dumps({'plan': aws.free_plan(), 'stack': None if not stack else {
        'name': stack['StackName'], 'status': stack['StackStatus'], 'outputs': stack.get('Outputs', [])}}, indent=2))
    if stack:
        events = aws.call('cloudformation', 'describe-stack-events', '--stack-name', aws.args.stack)['StackEvents'][:12]
        for event in reversed(events):
            print(event['ResourceStatus'], event['LogicalResourceId'], event.get('ResourceStatusReason', ''))


def install(aws, args):
    aws.free_plan()
    validate_release_tag(args.release_tag)
    outputs = aws.outputs()
    artifact = io.BytesIO()
    with tarfile.open(fileobj=artifact, mode='w:gz') as archive:
        for source, destination in [
            (HERE / 'deploy.py', 'deploy.py'),
            (REPO / 'scripts/configurar-env.py', 'configurar-env.py'),
            (HERE / 'distrischool-deploy.service', 'distrischool-deploy.service'),
            (HERE / 'distrischool-deploy.timer', 'distrischool-deploy.timer'),
            (HERE / 'bootstrap-app.sh', 'bootstrap-app.sh')]:
            archive.add(source, arcname=destination)
    encoded = base64.b64encode(artifact.getvalue()).decode()
    script = 'set -eu\ninstall -d -m 755 /opt/distrischool\n'
    script += "printf '%s' '" + encoded + "' | base64 -d | tar xz -C /opt/distrischool\n"
    script += app_env_command(f'/{args.stack}/app-env', args.region)
    script += 'PUBLIC_URL=' + shlex.quote(outputs['PublicUrl']) + ' RELEASE_TAG=' + shlex.quote(args.release_tag)
    script += ' bash /opt/distrischool/bootstrap-app.sh\n'
    print(aws.run(outputs['ServerId'], script))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=['check', 'provision', 'status', 'install', 'start', 'stop', 'delete'])
    parser.add_argument('--profile', required=True)
    parser.add_argument('--account-id', required=True)
    parser.add_argument('--region', default='us-east-2', choices=['us-east-2'])
    parser.add_argument('--stack', default='distrischool-demo')
    parser.add_argument('--aws-cli', default='aws')
    parser.add_argument('--env-file', default='.env.aws')
    parser.add_argument('--release-tag')
    parser.add_argument('--confirm-delete', action='store_true')
    args = parser.parse_args()
    if not re.fullmatch(r'[a-zA-Z][a-zA-Z0-9-]{0,63}', args.stack):
        parser.error('Nome de stack invalido.')
    aws = Aws(args)
    aws.identity()
    if args.action == 'check':
        print(json.dumps(aws.free_plan(), indent=2))
    elif args.action == 'provision':
        provision(aws, args)
    elif args.action == 'status':
        status(aws)
    elif args.action == 'install':
        if not args.release_tag:
            parser.error('install exige --release-tag deploy-<SHA>.')
        install(aws, args)
    elif args.action in ('start', 'stop'):
        if args.action == 'start':
            aws.free_plan()
        outputs = aws.outputs()
        print(json.dumps(aws.call('ec2', args.action + '-instances', '--instance-ids', outputs['ServerId'], outputs['WorkerId'])))
    elif args.action == 'delete':
        if not args.confirm_delete:
            parser.error('Remocao destroi bancos e volumes; exige --confirm-delete.')
        aws.call('cloudformation', 'delete-stack', '--stack-name', args.stack)
        print('Remocao solicitada. Aguarde DELETE_COMPLETE antes de remover os parametros privados no SSM.')


if __name__ == '__main__':
    try:
        main()
    except (ValueError, RuntimeError, FileNotFoundError, TimeoutError) as error:
        raise SystemExit(str(error))
