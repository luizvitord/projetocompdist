"""Exercita o script real com falhas controladas na fronteira do Docker CLI."""
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().parents[1] / 'ci' / 'ghcr.sh'
IMAGE = 'ghcr.io/luizvitord/projetocompdist/gestao-escolar-service:abc123'


class GhcrTest(unittest.TestCase):
    def run_ghcr(self, operation, error='', failures=0, token='token-de-teste', image=IMAGE):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        root = Path(temporary.name)
        docker = root / 'docker'
        docker.write_text(r'''#!/usr/bin/env python3
import json, os, pathlib, sys
calls = pathlib.Path(os.environ['CALLS'])
count = len(calls.read_text().splitlines()) if calls.exists() else 0
record = {'args': sys.argv[1:], 'config': os.environ.get('DOCKER_CONFIG')}
if sys.argv[1:2] == ['login']:
    record['stdin'] = sys.stdin.read()
with calls.open('a') as stream:
    stream.write(json.dumps(record) + '\n')
if count < int(os.environ['FAILURES']):
    print(os.environ['ERROR'], file=sys.stderr)
    sys.exit(42)
print('operacao concluida')
''')
        docker.chmod(0o700)
        pause = root / 'sleep'
        pause.write_text('#!/bin/sh\nprintf "%s\\n" "$1" >> "$DELAYS"\n')
        pause.chmod(0o700)
        calls = root / 'calls.jsonl'
        delays = root / 'delays'
        env = dict(os.environ, PATH=str(root) + os.pathsep + os.environ['PATH'],
                   CALLS=str(calls), DELAYS=str(delays), FAILURES=str(failures),
                   ERROR=error, GHCR_TOKEN=token, GITHUB_ACTOR='operador',
                   DOCKER_CONFIG=str(root / 'anonymous'))
        arguments = [operation] + ([] if operation == 'login' else [image])
        result = subprocess.run(['bash', str(SCRIPT), *arguments], env=env,
                                text=True, capture_output=True)
        records = [json.loads(line) for line in calls.read_text().splitlines()] if calls.exists() else []
        waits = [int(value) for value in delays.read_text().splitlines()] if delays.exists() else []
        return result, records, waits

    def test_login_recovers_from_eof_and_resends_token_on_every_attempt(self):
        result, calls, waits = self.run_ghcr('login', 'Error response from daemon: Get "https://ghcr.io/v2/": EOF', 2)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(3, len(calls))
        self.assertEqual([10, 20], waits)
        for call in calls:
            self.assertEqual(['login', 'ghcr.io', '--username', 'operador', '--password-stdin'], call['args'])
            self.assertEqual('token-de-teste', call['stdin'])
        self.assertNotIn('token-de-teste', result.stdout + result.stderr)

    def test_push_recovers_without_changing_image_reference(self):
        result, calls, waits = self.run_ghcr('push', 'Patch "https://ghcr.io/v2/example/blobs/uploads/id": unexpected EOF', 1)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual([['push', IMAGE], ['push', IMAGE]], [call['args'] for call in calls])
        self.assertEqual([10], waits)

    def test_public_manifest_check_preserves_isolated_docker_config(self):
        result, calls, waits = self.run_ghcr('inspect', 'Get "https://ghcr.io/v2/": net/http: TLS handshake timeout', 1, token='')
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(2, len(calls))
        self.assertEqual(['manifest', 'inspect', IMAGE], calls[-1]['args'])
        self.assertTrue(calls[-1]['config'].endswith('/anonymous'))
        self.assertEqual([10], waits)

    def test_persistent_eof_keeps_failure_after_bounded_backoff(self):
        result, calls, waits = self.run_ghcr('push', 'EOF', 9)
        self.assertEqual(42, result.returncode)
        self.assertEqual(4, len(calls))
        self.assertEqual([10, 20, 40], waits)

    def test_transient_network_and_http_failures_recover(self):
        for error in (
            'read tcp: connection reset by peer',
            'dial tcp: i/o timeout',
            'Get "https://ghcr.io/v2/": context deadline exceeded',
            'unexpected status from POST request: 429 Too Many Requests',
            'received unexpected HTTP status: 503 Service Unavailable',
        ):
            with self.subTest(error=error):
                result, calls, waits = self.run_ghcr('push', error, 1)
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertEqual(2, len(calls))
                self.assertEqual([10], waits)

    def test_permanent_or_unrecognized_failure_is_not_retried(self):
        for error in (
            'unauthorized: authentication required',
            'denied: permission_denied: write_package',
            'received unexpected HTTP status: 403 Forbidden',
            'manifest unknown',
            'tag does not exist: example:missing',
            'x509: certificate signed by unknown authority',
            'unknown error',
            'unauthorized: authentication required\nEOF',
        ):
            with self.subTest(error=error):
                result, calls, waits = self.run_ghcr('push', error, 9)
                self.assertEqual(42, result.returncode)
                self.assertEqual(1, len(calls))
                self.assertEqual([], waits)

    def test_success_is_executed_only_once(self):
        result, calls, waits = self.run_ghcr('push')
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(1, len(calls))
        self.assertEqual([], waits)

    def test_missing_token_stops_before_docker(self):
        result, calls, waits = self.run_ghcr('login', token='')
        self.assertEqual(2, result.returncode)
        self.assertEqual([], calls)
        self.assertEqual([], waits)

    def test_build_and_test_commands_cannot_be_retried_by_registry_helper(self):
        result, calls, waits = self.run_ghcr('build')
        self.assertEqual(2, result.returncode)
        self.assertEqual([], calls)
        self.assertEqual([], waits)

    def test_foreign_registry_is_rejected_before_docker(self):
        result, calls, waits = self.run_ghcr('push', image='example.org/project/service:tag')
        self.assertEqual(2, result.returncode)
        self.assertEqual([], calls)
        self.assertEqual([], waits)


if __name__ == '__main__':
    unittest.main()
