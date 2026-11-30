import importlib.util
import pathlib
import base64
import os
import subprocess
import tempfile
import unittest
from unittest.mock import patch
from types import SimpleNamespace


class AzureManageTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        path = pathlib.Path(__file__).resolve().parents[1] / 'manage.py'
        spec = importlib.util.spec_from_file_location('azure_manage', path)
        cls.module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cls.module)

    def account(self):
        return {'subscriptionId': 'personal', 'tenantId': 'tenant', 'state': 'Enabled',
                'subscriptionPolicies': {'quotaId': 'FreeTrial_2014-09-01', 'spendingLimit': 'On'}}

    def test_only_expected_personal_trial_with_spending_limit_is_allowed(self):
        self.module.validate_subscription(self.account(), 'personal', 'tenant')
        for key, value in [('subscriptionId', 'work'), ('tenantId', 'work'), ('state', 'Disabled')]:
            details = self.account()
            details[key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.module.validate_subscription(details, 'personal', 'tenant')
        for policy in [{}, {'quotaId': 'PayAsYouGo_2014-09-01', 'spendingLimit': 'On'},
                       {'quotaId': 'FreeTrial_2014-09-01', 'spendingLimit': 'Off'},
                       {'quotaId': 'FreeTrial_2014-09-01', 'spendingLimit': 'CurrentPeriodOff'}]:
            details = self.account()
            details['subscriptionPolicies'] = policy
            with self.subTest(policy=policy), self.assertRaises(ValueError):
                self.module.validate_subscription(details, 'personal', 'tenant')

    def sku(self):
        return {'family': 'standardDSv5Family', 'restrictions': [], 'capabilities': [
            {'name': 'vCPUs', 'value': '2'}, {'name': 'MemoryGB', 'value': '8'},
            {'name': 'CpuArchitectureType', 'value': 'x64'}]}

    def quotas(self):
        return [{'name': {'value': name}, 'currentValue': 0, 'limit': 4}
                for name in ('cores', 'standardDSv5Family')]

    def test_two_nodes_must_fit_both_quotas_and_available_sku(self):
        self.module.validate_capacity(self.sku(), self.quotas())
        for index in (0, 1):
            quotas = self.quotas()
            quotas[index]['currentValue'] = 1
            with self.subTest(index=index), self.assertRaises(ValueError):
                self.module.validate_capacity(self.sku(), quotas)
        sku = self.sku()
        sku['restrictions'] = [{'type': 'Location', 'reasonCode': 'NotAvailableForSubscription'}]
        with self.assertRaises(ValueError):
            self.module.validate_capacity(sku, self.quotas())
        with self.assertRaises(ValueError):
            self.module.validate_capacity(self.sku(), [])

    def test_quota_numbers_returned_as_strings_by_cli_are_supported(self):
        quotas = self.quotas()
        for quota in quotas:
            quota['limit'] = str(quota['limit'])
            quota['currentValue'] = str(quota['currentValue'])
        self.module.validate_capacity(self.sku(), quotas)

    def test_small_or_arm_vm_is_not_silently_accepted(self):
        for name, value in [('MemoryGB', '4'), ('vCPUs', '1'), ('CpuArchitectureType', 'Arm64')]:
            sku = self.sku()
            next(item for item in sku['capabilities'] if item['name'] == name)['value'] = value
            with self.subTest(name=name), self.assertRaises(ValueError):
                self.module.validate_capacity(sku, self.quotas())

    def test_secrets_only_travel_in_protected_parameters(self):
        payload = self.module.command_payload('test-script', {'APP_ENV_B64': 'private-value'}, 'eastus2')
        props = payload['properties']
        self.assertEqual([{'name': 'APP_ENV_B64', 'value': 'private-value'}], props['protectedParameters'])
        self.assertNotIn('private-value', props['source']['script'])
        self.assertNotIn('parameters', props)
        self.assertTrue(props['treatFailureAsDeploymentFailure'])
        self.assertFalse(props['asyncExecution'])

    def test_provisioned_command_is_not_yet_successful(self):
        self.assertIsNone(self.module.command_result({'properties': {'provisioningState': 'Succeeded'}}))
        self.assertIsNone(self.module.command_result({'properties': {'instanceView': {'executionState': 'Running'}}}))
        good = {'properties': {'instanceView': {'executionState': 'Succeeded', 'exitCode': 0, 'output': 'ready'}}}
        self.assertEqual('ready', self.module.command_result(good))
        for state, code in [('Failed', 1), ('Succeeded', 1), ('TimedOut', -1)]:
            response = {'properties': {'instanceView': {'executionState': state, 'exitCode': code}}}
            with self.subTest(state=state), self.assertRaises(RuntimeError):
                self.module.command_result(response)

    def test_errors_do_not_disclose_remote_stdout_or_stderr(self):
        response = {'properties': {'instanceView': {'executionState': 'Failed', 'exitCode': 1,
                                                    'error': 'secret-value', 'output': 'another-secret'}}}
        with self.assertRaises(RuntimeError) as context:
            self.module.command_result(response)
        self.assertNotIn('secret', str(context.exception))

    def test_unowned_resource_group_is_never_reused(self):
        for group in [{}, {'tags': {'Project': 'distrischool-demo'}},
                      {'tags': {'ManagedBy': 'someone-else'}}]:
            with self.assertRaises(ValueError):
                self.module.validate_group(group, 'personal')
        self.module.validate_group({'tags': {'Project': 'distrischool-demo',
                                            'ManagedBy': 'distrischool-azure-cli',
                                            'Subscription': 'personal'}}, 'personal')

    def test_polling_does_not_launch_bootstrap_again(self):
        client = self.module.Azure.__new__(self.module.Azure)
        client.group = lambda: {'location': 'eastus2'}
        calls = []
        responses = iter([{}, {'properties': {'provisioningState': 'Succeeded'}},
                          {'properties': {'instanceView': {'executionState': 'Running'}}},
                          {'properties': {'provisioningState': 'Succeeded',
                                          'instanceView': {'executionState': 'Succeeded', 'exitCode': 0, 'output': 'ready'}}}, {}])
        def rest(method, *args, **kwargs):
            calls.append(method)
            return next(responses)
        client.rest = rest
        with patch.object(self.module.time, 'sleep'):
            self.assertEqual('ready', client.run('/vm', 'script', {'PRIVATE': 'value'}))
        self.assertEqual(['put', 'get', 'get', 'get', 'delete'], calls)

    def test_successful_script_waits_for_arm_before_cleanup_without_reexecution(self):
        client = self.module.Azure.__new__(self.module.Azure)
        client.group = lambda: {'location': 'eastus2'}
        calls = []
        arm_ready = False
        def rest(method, *args, **kwargs):
            nonlocal arm_ready
            calls.append(method)
            if method == 'put':
                return {}
            if method == 'get':
                state = 'Succeeded' if calls.count('get') > 1 else 'Creating'
                arm_ready = state == 'Succeeded'
                return {'properties': {'provisioningState': state, 'instanceView': {
                    'executionState': 'Succeeded', 'exitCode': 0, 'output': 'ready'}}}
            if not arm_ready:
                raise RuntimeError('Conflict: ARM ainda criando o recurso.')
            return {}
        client.rest = rest
        with patch.object(self.module.time, 'sleep'):
            self.assertEqual('ready', client.run('/vm', 'script'))
        self.assertEqual(['put', 'get', 'get', 'delete'], calls)

    def test_cleanup_failure_does_not_turn_successful_script_into_failed_install(self):
        client = self.module.Azure.__new__(self.module.Azure)
        client.group = lambda: {'location': 'eastus2'}
        calls = []
        def rest(method, *args, **kwargs):
            calls.append(method)
            if method == 'delete':
                raise RuntimeError('private-error-detail')
            return {'properties': {'provisioningState': 'Succeeded', 'instanceView': {
                'executionState': 'Succeeded', 'exitCode': 0, 'output': 'ready'}}}
        client.rest = rest
        with patch.object(self.module.time, 'sleep'), patch('builtins.print') as output:
            self.assertEqual('ready', client.run('/vm', 'script'))
        self.assertEqual(['put', 'get', 'delete'], calls)
        text = ' '.join(str(call) for call in output.call_args_list)
        self.assertIn('limpeza', text)
        self.assertNotIn('private-error-detail', text)

    def test_transient_get_is_retried_without_repeating_put(self):
        client = self.module.Azure.__new__(self.module.Azure)
        client.group = lambda: {'location': 'eastus2'}
        calls = []
        def rest(method, *args, **kwargs):
            calls.append(method)
            if method == 'get' and calls.count('get') == 1:
                raise self.module.AzureCommandError('Azure rest get: detalhe omitido.', transient=True)
            return {'properties': {'provisioningState': 'Succeeded', 'instanceView': {
                'executionState': 'Succeeded', 'exitCode': 0, 'output': 'ready'}}}
        client.rest = rest
        with patch.object(self.module.time, 'sleep'):
            self.assertEqual('ready', client.run('/vm', 'script'))
        self.assertEqual(['put', 'get', 'get', 'delete'], calls)

    def test_repeated_transient_get_failures_are_bounded(self):
        client = self.module.Azure.__new__(self.module.Azure)
        client.group = lambda: {'location': 'eastus2'}
        calls = []
        def rest(method, *args, **kwargs):
            calls.append(method)
            if method == 'get':
                raise self.module.AzureCommandError('Azure rest get: detalhe omitido.', transient=True)
            return {}
        client.rest = rest
        with patch.object(self.module.time, 'sleep'), self.assertRaisesRegex(RuntimeError, 'antes de repetir'):
            client.run('/vm', 'script')
        self.assertEqual(['put', 'get', 'get', 'get'], calls)

    def test_private_cli_error_identifies_method_and_transient_transport_without_secret(self):
        client = self.module.Azure.__new__(self.module.Azure)
        client.args = SimpleNamespace(az_cli='az', subscription='personal')
        client.env = {}
        failed = SimpleNamespace(returncode=1, stderr="ConnectionResetError(104, 'Connection reset by peer') private-value")
        with patch.object(self.module.subprocess, 'run', return_value=failed), self.assertRaises(RuntimeError) as caught:
            client.call('rest', '--method', 'get', '--url', 'https://management.azure.com/test', private=True)
        self.assertIn('rest get', str(caught.exception))
        self.assertNotIn('private-value', str(caught.exception))
        self.assertTrue(caught.exception.transient)

    def test_failed_execution_is_not_hidden_by_cleanup_handling(self):
        client = self.module.Azure.__new__(self.module.Azure)
        client.group = lambda: {'location': 'eastus2'}
        calls = []
        def rest(method, *args, **kwargs):
            calls.append(method)
            return {'properties': {'provisioningState': 'Failed', 'instanceView': {
                'executionState': 'Failed', 'exitCode': 1}}}
        client.rest = rest
        with patch.object(self.module.time, 'sleep'), self.assertRaisesRegex(RuntimeError, 'Run Command falhou'):
            client.run('/vm', 'script')
        self.assertEqual(['put', 'get'], calls)

    def test_remote_env_is_private_idempotent_and_never_overwrites_different_values(self):
        script = self.module.install_script('https://demo.eastus2.cloudapp.azure.com', 'deploy-' + 'a' * 40)
        python = script.split("python3 - <<'PY'\n", 1)[1].split('\nPY\n', 1)[0]
        with tempfile.TemporaryDirectory() as directory:
            path = pathlib.Path(directory) / 'app.env'
            code = python.replace('/etc/distrischool/app.env', str(path))
            def run(value):
                return subprocess.run(['python3', '-c', code], env={**os.environ, 'APP_ENV_B64': base64.b64encode(value).decode()},
                                      capture_output=True, text=True)
            self.assertEqual(0, run(b'JWT_SECRET=first-private-value\n').returncode)
            self.assertEqual(0o600, path.stat().st_mode & 0o777)
            self.assertEqual(0, run(b'JWT_SECRET=first-private-value\n').returncode)
            result = run(b'JWT_SECRET=second-private-value\n')
            self.assertNotEqual(0, result.returncode)
            self.assertEqual(b'JWT_SECRET=first-private-value\n', path.read_bytes())
            self.assertNotIn('private-value', result.stdout + result.stderr)

    def test_stop_deallocates_existing_vm_after_partial_arm_failure(self):
        calls = []
        args = SimpleNamespace(group='distrischool-demo')
        def call(*command):
            calls.append(command)
            if command[:2] == ('vm', 'list'):
                return [{'name': 'distrischool-server'}]
            return {}
        client = SimpleNamespace(group=lambda: {'location': 'eastus2'}, call=call)
        self.module.power(client, args, start=False)
        self.assertEqual(('vm', 'deallocate', '--resource-group', 'distrischool-demo',
                          '--name', 'distrischool-server'), calls[-1])

    def test_unregistered_compute_stops_before_sku_query(self):
        client = self.module.Azure.__new__(self.module.Azure)
        calls = []
        def call(*command):
            calls.append(command)
            return {'registrationState': 'NotRegistered'}
        client.call = call
        with self.assertRaisesRegex(ValueError, 'registrado'):
            client.capacity()
        self.assertEqual([('provider', 'show', '--namespace', 'Microsoft.Compute')], calls)


if __name__ == '__main__':
    unittest.main()
