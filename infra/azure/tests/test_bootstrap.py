"""Exercita o token real do bootstrap sem root, apt ou conexoes externas."""
import base64
import os
from pathlib import Path
import stat
import subprocess
import tempfile
import unittest

BOOTSTRAP = Path(__file__).resolve().parents[1] / 'bootstrap-node.sh'


class BootstrapTokenTest(unittest.TestCase):
    def run_token(self, target, token, encoded=None):
        definitions = BOOTSTRAP.read_text().split('# Inicio do bootstrap', 1)[0]
        script = definitions + '\npersist_join_token "$TOKEN_TARGET" "$TOKEN_INPUT"\n'
        value = encoded if encoded is not None else base64.b64encode(token).decode()
        return subprocess.run(['bash', '-c', script], capture_output=True,
                              env=dict(os.environ, TOKEN_TARGET=str(target), TOKEN_INPUT=value))

    def test_creates_private_token_without_printing_it(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / 'join-token'
            token = b'fixture-token-123456789012345678901234567890'
            result = self.run_token(target, token)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(target.read_bytes(), token)
            self.assertEqual(stat.S_IMODE(target.stat().st_mode), 0o600)
            self.assertNotIn(token, result.stdout + result.stderr)

    def test_refuses_different_token_and_preserves_existing(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / 'join-token'
            target.write_bytes(b'original-token')
            result = self.run_token(target, b'new-token')
            self.assertNotEqual(result.returncode, 0)
            self.assertEqual(target.read_bytes(), b'original-token')
            self.assertNotIn(b'new-token', result.stdout + result.stderr)
            self.assertEqual(list(Path(directory).iterdir()), [target])

    def test_same_token_is_idempotent(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / 'join-token'
            target.write_bytes(b'original-token')
            result = self.run_token(target, b'original-token')
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(target.read_bytes(), b'original-token')
            self.assertEqual(stat.S_IMODE(target.stat().st_mode), 0o600)

    def test_rejects_empty_token(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / 'join-token'
            result = self.run_token(target, b'')
            self.assertNotEqual(result.returncode, 0)
            self.assertFalse(target.exists())
            self.assertEqual(list(Path(directory).iterdir()), [])

    def test_invalid_base64_does_not_replace_existing_token(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / 'join-token'
            target.write_bytes(b'original-token')
            result = self.run_token(target, b'', encoded='not%%base64')
            self.assertNotEqual(result.returncode, 0)
            self.assertEqual(target.read_bytes(), b'original-token')
            self.assertEqual(list(Path(directory).iterdir()), [target])


if __name__ == '__main__':
    unittest.main()
