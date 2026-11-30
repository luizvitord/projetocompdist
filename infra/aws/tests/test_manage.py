import importlib.util
import pathlib
import tempfile
import unittest
from unittest.mock import patch
from types import SimpleNamespace

MODULE = pathlib.Path(__file__).resolve().parents[1] / 'manage.py'


class ManageTest(unittest.TestCase):
    def setUp(self):
        spec = importlib.util.spec_from_file_location('aws_manage', MODULE)
        self.module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(self.module)

    def test_wrong_account_is_rejected(self):
        with self.assertRaisesRegex(ValueError, 'conta'):
            self.module.validate_account({'Account': '111111111111'}, '455012390303')

    def test_paid_or_inactive_plan_is_rejected(self):
        for plan in [{'accountPlanType': 'PAID', 'accountPlanStatus': 'ACTIVE'},
                     {'accountPlanType': 'FREE', 'accountPlanStatus': 'EXPIRED'}]:
            with self.assertRaisesRegex(ValueError, 'FREE/ACTIVE'):
                self.module.validate_plan(plan)

    def test_no_credit_is_rejected(self):
        with self.assertRaisesRegex(ValueError, 'saldo'):
            self.module.validate_plan({'accountPlanType': 'FREE', 'accountPlanStatus': 'ACTIVE',
                                       'accountPlanRemainingCredits': {'amount': 0}})

    def test_valid_plan_returns_remaining_credits(self):
        self.assertEqual(100, self.module.validate_plan({
            'accountPlanType': 'FREE', 'accountPlanStatus': 'ACTIVE',
            'accountPlanRemainingCredits': {'amount': 100}}))

    def test_private_command_uses_a_file_and_does_not_echo_secret(self):
        command = self.module.app_env_command('/distrischool-demo/app-env', 'us-east-2')
        self.assertIn('--with-decryption', command)
        self.assertIn('> /etc/distrischool/app.env', command)
        self.assertNotIn('set -x', command)

    def test_only_approved_release_tag_can_be_installed(self):
        self.assertEqual('deploy-' + 'a' * 40, self.module.validate_release_tag('deploy-' + 'a' * 40))
        for bad in ['latest', 'deploy-abc', 'deploy-a;rm -rf /', '../other']:
            with self.assertRaises(ValueError):
                self.module.validate_release_tag(bad)

    def test_missing_configuration_stops_before_aws_mutation(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaises(FileNotFoundError):
                self.module.private_env(pathlib.Path(directory) / 'absent.env')

    def test_ssm_eventual_consistency_retries_poll_without_resending(self):
        client = self.module.Aws(SimpleNamespace())
        calls = []
        responses = iter([{'Command': {'CommandId': 'abc'}},
                          RuntimeError('InvocationDoesNotExist'),
                          {'Status': 'Success', 'StandardOutputContent': 'ready'}])
        def fake_call(*args):
            calls.append(args[:2])
            response = next(responses)
            if isinstance(response, Exception):
                raise response
            return response
        client.call = fake_call
        with patch.object(self.module.time, 'sleep'):
            self.assertEqual('ready', client.run('i-123', 'true'))
        self.assertEqual(1, calls.count(('ssm', 'send-command')))
        self.assertEqual(2, calls.count(('ssm', 'get-command-invocation')))


if __name__ == '__main__':
    unittest.main()
