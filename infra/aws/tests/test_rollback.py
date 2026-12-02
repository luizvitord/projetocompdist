"""Prova de recuperação da configuração efetiva, além do registro da release."""
import copy
import json
from pathlib import Path
import unittest
from unittest.mock import patch

import test_deploy as fixtures
from test_deploy import deploy, FakeCluster, REPO, SHA, SERVICES


class Cluster(FakeCluster):
    def __init__(self):
        super().__init__()
        self.live = None
        self.fail = None
        self.recovery_fails = False
        self.candidate_failed = False
        self.change = None

    def __call__(self, args, data=None):
        if args[0] == 'kustomize':
            super().__call__(args, data)
            items = [{'apiVersion': 'apps/v1', 'kind': 'Deployment',
                      'metadata': {'name': service, 'namespace': 'distrischool'},
                      'spec': {'template': {'spec': {'containers': [
                          {'name': service, 'image': image['name'] + '@' + image['digest']}]}}}}
                     for service, image in zip(SERVICES, self.customization['images'])]
            items += [{'apiVersion': 'apps/v1', 'kind': 'StatefulSet',
                       'metadata': {'name': 'postgres-escolar', 'namespace': 'distrischool'},
                       'spec': {'replicas': 1}},
                      {'apiVersion': 'v1', 'kind': 'ConfigMap',
                       'metadata': {'name': 'app-' + self.customization['images'][0]['digest'][-8:],
                                    'namespace': 'distrischool'},
                       'data': {'url': self.customization['configMapGenerator'][0]['literals'][0]}}]
            if self.change:
                self.change(items)
            return json.dumps({'apiVersion': 'v1', 'kind': 'List', 'items': items})
        if 'create' in args and '--dry-run=client' in args:
            self.calls.append(args)
            return data
        if 'apply' in args:
            # Apply pode alterar objetos ANTES de reportar erro.
            self.live = json.loads(data)
            result = super().__call__(args, data)
            if self.candidate_failed and self.recovery_fails:
                raise deploy.DeployError('indisponível')
            if self.fail == 'apply':
                self.fail = None
                self.candidate_failed = True
                raise deploy.DeployError('apply parcial')
            return result
        if 'rollout' in args and self.fail == 'rollout':
            self.fail = None
            self.candidate_failed = True
            raise deploy.DeployError('rollout falhou')
        return super().__call__(args, data)


class RollbackTests(unittest.TestCase):
    setUp = fixtures.ReconcileTests.setUp
    reconcile = fixtures.ReconcileTests.reconcile

    def initial(self):
        cluster = Cluster()
        self.reconcile(cluster)
        good = copy.deepcopy(cluster.live)
        self.manifest['commit'] = 'c' * 40
        self.manifest['bundle']['url'] = f'https://github.com/{REPO}/releases/download/deploy-' + 'c' * 40 + '/deploy.tar.gz'
        self.manifest['images'] = {name: f'ghcr.io/{REPO}/{name}@sha256:' + 'd' * 64 for name in SERVICES}
        return cluster, good

    def state(self):
        return json.loads((self.config.state_dir / 'status.json').read_text())

    def test_partial_apply_rollout_and_smoke_restore_previous_configuration_offline(self):
        for stage in ('apply', 'rollout', 'smoke'):
            with self.subTest(stage=stage):
                self.setUp()
                cluster, good = self.initial()
                cluster.fail = stage
                smokes = []
                def smoke(url):
                    smokes.append(url)
                    if stage == 'smoke' and len(smokes) == 1:
                        raise deploy.DeployError('smoke falhou')
                with patch.object(deploy, 'download', side_effect=AssertionError('rollback deve ser offline')):
                    with self.assertRaises(deploy.DeployError):
                        self.reconcile(cluster, smoke)
                self.assertEqual(cluster.live, good)
                self.assertEqual(len(cluster.applied), 3)
                self.assertEqual(self.state()['status'], 'rolled_back')
                self.assertEqual(self.state()['activeCommit'], SHA)
                self.assertEqual(self.state()['attemptedCommit'], 'c' * 40)
                self.assertTrue(smokes, 'rollback precisa verificar o smoke')
                self.assertEqual(json.loads((self.config.state_dir / 'release.json').read_text())['commit'], SHA)

    def test_bad_commit_is_not_reapplied_by_timer_but_new_commit_can_advance(self):
        cluster, good = self.initial()
        cluster.fail = 'rollout'
        with self.assertRaises(deploy.DeployError):
            self.reconcile(cluster)
        count = len(cluster.applied)
        with self.assertRaises(deploy.DeployError):
            self.reconcile(cluster)
        self.assertEqual(len(cluster.applied), count)
        self.assertEqual(cluster.live, good)
        self.manifest['commit'] = 'e' * 40
        self.manifest['bundle']['url'] = f'https://github.com/{REPO}/releases/download/deploy-' + 'e' * 40 + '/deploy.tar.gz'
        self.assertEqual(self.reconcile(cluster), 'applied')

    def test_failed_recovery_is_explicit_and_retried_before_next_release(self):
        cluster, good = self.initial()
        cluster.fail = 'apply'
        cluster.recovery_fails = True
        with self.assertRaises(deploy.DeployError):
            self.reconcile(cluster)
        self.assertEqual(self.state()['status'], 'rollback_failed')
        self.assertIsNone(self.state()['activeCommit'])
        self.assertTrue((self.config.state_dir / 'pending.json').exists())
        cluster.recovery_fails = False
        with self.assertRaises(deploy.DeployError):
            self.reconcile(cluster)
        self.assertEqual(cluster.live, good)
        self.assertEqual(self.state()['status'], 'rolled_back')
        self.assertFalse((self.config.state_dir / 'pending.json').exists())

    def test_interruption_after_apply_is_recovered_on_next_execution(self):
        cluster, good = self.initial()
        def interrupt(url):
            raise KeyboardInterrupt()
        with self.assertRaises(KeyboardInterrupt):
            self.reconcile(cluster, interrupt)
        self.assertTrue((self.config.state_dir / 'pending.json').exists())
        self.assertNotEqual(cluster.live, good)
        with self.assertRaises(deploy.DeployError):
            self.reconcile(cluster)
        self.assertEqual(cluster.live, good)
        self.assertEqual(self.state()['status'], 'rolled_back')

    def test_first_install_failure_has_no_invented_rollback(self):
        cluster = Cluster()
        cluster.fail = 'rollout'
        with self.assertRaises(deploy.DeployError):
            self.reconcile(cluster)
        self.assertEqual(self.state()['status'], 'failed')
        self.assertIsNone(self.state()['activeCommit'])
        self.assertEqual(self.state()['rollback'], 'unavailable')
        self.assertEqual(len(cluster.applied), 1)

    def test_checkpoint_is_private_and_not_replaced_on_failure(self):
        cluster, _ = self.initial()
        checkpoint = self.config.state_dir / 'last-good.json'
        self.assertEqual(checkpoint.stat().st_mode & 0o777, 0o600)
        previous = checkpoint.read_bytes()
        cluster.fail = 'rollout'
        with self.assertRaises(deploy.DeployError):
            self.reconcile(cluster)
        self.assertEqual(checkpoint.read_bytes(), previous)
        for path in self.config.state_dir.glob('*.json'):
            self.assertEqual(path.stat().st_mode & 0o777, 0o600)

    def test_storage_changes_and_new_workloads_fail_before_apply(self):
        for change in (lambda items: items[-2]['spec'].update(replicas=2),
                       lambda items: items.append({'apiVersion': 'apps/v1', 'kind': 'Deployment',
                                                   'metadata': {'name': 'extra', 'namespace': 'distrischool'}})):
            with self.subTest(change=change):
                self.setUp()
                cluster, good = self.initial()
                cluster.change = change
                with self.assertRaises(deploy.DeployError):
                    self.reconcile(cluster)
                self.assertEqual(len(cluster.applied), 1)
                self.assertEqual(cluster.live, good)

    def test_explicit_retry_is_possible_without_removing_quarantine_files(self):
        cluster, _ = self.initial()
        cluster.fail = 'rollout'
        with self.assertRaises(deploy.DeployError):
            self.reconcile(cluster)
        result = deploy.reconcile(self.manifest, self.payload, self.config, cluster, lambda url: None,
                                  retry_failed=True)
        self.assertEqual(result, 'applied')
        self.assertEqual(self.reconcile(cluster), 'unchanged')

    def test_legacy_preflight_error_preserves_confirmed_state_for_next_update(self):
        cluster, good = self.initial()
        (self.config.state_dir / 'last-good.json').unlink()
        original_status = (self.config.state_dir / 'status.json').read_bytes()
        with self.assertRaises(deploy.DeployError):
            deploy.reconcile(self.manifest, b'corrupt', self.config, cluster, lambda url: None)
        self.assertEqual(cluster.live, good)
        self.assertEqual((self.config.state_dir / 'status.json').read_bytes(), original_status)
        with patch.object(deploy, 'download', return_value=self.payload):
            self.assertEqual(self.reconcile(cluster), 'applied')

    def test_legacy_checkpoint_must_be_verified_before_mutation(self):
        cluster, good = self.initial()
        (self.config.state_dir / 'last-good.json').unlink()
        with patch.object(deploy, 'download', side_effect=deploy.DeployError('offline')):
            with self.assertRaises(deploy.DeployError):
                self.reconcile(cluster)
        self.assertEqual(len(cluster.applied), 1)
        self.assertEqual(cluster.live, good)

    def test_legacy_checkpoint_can_restore_old_bundle_after_smoke_failure(self):
        cluster, good = self.initial()
        (self.config.state_dir / 'last-good.json').unlink()
        calls = []
        def smoke(url):
            calls.append(url)
            if len(calls) == 2:  # confirmação legado, tentativa nova, recuperação
                raise deploy.DeployError('smoke falhou')
        with patch.object(deploy, 'download', return_value=self.payload):
            with self.assertRaises(deploy.DeployError):
                self.reconcile(cluster, smoke)
        self.assertEqual(cluster.live, good)
        self.assertEqual(len(calls), 3)

    def test_healthy_configuration_remains_usable_after_same_commit_change_failed(self):
        cluster = Cluster()
        self.reconcile(cluster)
        self.config.public_url = 'https://changed.example'
        cluster.fail = 'rollout'
        with self.assertRaises(deploy.DeployError):
            self.reconcile(cluster)
        self.config.public_url = 'https://school.example'
        self.assertEqual(self.reconcile(cluster), 'unchanged')

    def test_interruption_after_successful_checkpoint_finishes_confirmation(self):
        cluster, _ = self.initial()
        with patch.object(deploy, 'confirm_state', side_effect=KeyboardInterrupt()):
            with self.assertRaises(KeyboardInterrupt):
                self.reconcile(cluster)
        attempts = len(cluster.applied)
        self.assertEqual(self.reconcile(cluster), 'unchanged')
        self.assertEqual(self.state()['status'], 'applied')
        self.assertEqual(self.state()['activeCommit'], 'c' * 40)
        self.assertEqual(len(cluster.applied), attempts)

    def test_rollout_wait_uses_one_deadline_for_all_workloads(self):
        cluster = Cluster()
        with patch.object(deploy.time, 'monotonic', side_effect=[100, 101, 701]):
            with self.assertRaises(deploy.DeployError):
                deploy.verify_rollouts(cluster)
        self.assertEqual(len(cluster.calls), 1)
        self.assertIn('--timeout=599s', cluster.calls[0])

    def test_cli_recovers_before_fetching_release_even_without_env(self):
        self.env.unlink()
        order = []
        def recover(config):
            order.append('recover')
        argv = ['deploy.py', '--public-url', self.config.public_url, '--env-file', str(self.env),
                '--state-dir', str(self.config.state_dir)]
        with patch.object(deploy.sys, 'argv', argv), patch.object(deploy, 'recover_pending', recover), \
                patch.object(deploy, 'fetch_release') as fetch, patch('sys.stderr', new=fixtures.io.StringIO()):
            self.assertEqual(deploy.main(), 1)
        self.assertEqual(order, ['recover'])
        fetch.assert_not_called()

    def test_kubectl_multi_document_json_stream_is_normalized_before_apply(self):
        cluster = Cluster()
        def run(args, data=None):
            if 'create' in args and '--dry-run=client' in args:
                return '\n'.join(json.dumps(item) for item in json.loads(data)['items'])
            return cluster(args, data)
        self.assertEqual(deploy.reconcile(self.manifest, self.payload, self.config, run, lambda url: None), 'applied')
        self.assertEqual(len(cluster.live['items']), len(SERVICES) + 2)

    def test_invalid_or_empty_kubectl_stream_prevents_apply(self):
        for output in ('', '{"kind": "List", "items": []}', '{"kind": "List", "items": []}\ngarbage'):
            cluster = Cluster()
            def run(args, data=None):
                return output if 'create' in args else cluster(args, data)
            with self.subTest(output=output), self.assertRaises(deploy.DeployError):
                deploy.reconcile(self.manifest, self.payload, self.config, run, lambda url: None)
            self.assertFalse(cluster.applied)


if __name__ == '__main__':
    unittest.main()
