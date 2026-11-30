"""Executa o gate real do bootstrap com kubectl e sleep simulados, sem acessar um cluster."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

BOOTSTRAP = Path(__file__).resolve().parents[1] / "bootstrap-app.sh"


class BootstrapReadinessTest(unittest.TestCase):
    def run_gate(self, nodes):
        # O restante cria usuário/implanta aplicação; nenhum desses comandos entra no teste.
        gate, boundary, _ = BOOTSTRAP.read_text().partition("\nid distrischool ")
        self.assertTrue(boundary, "Não foi localizada a fronteira anterior à criação do usuário.")
        gate = gate.replace("/usr/local/bin/kubectl", "kubectl") + "\nprintf 'NEXT_STAGE\\n'\n"
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            kubectl = root / "kubectl"
            kubectl.write_text('''#!/bin/sh
printf '%s\\n' "$1" >> "$TEST_KUBECTL_LOG"
if [ "$1" = get ]; then
  printf '%s\\n' "$TEST_NODES"
elif [ "$1" = wait ]; then
  exit 0
else
  exit 99
fi
''')
            sleep = root / "sleep"
            sleep.write_text("#!/bin/sh\nexit 0\n")
            kubectl.chmod(0o755)
            sleep.chmod(0o755)
            log = root / "kubectl.log"
            environment = os.environ.copy()
            environment.update(PATH=str(root) + os.pathsep + environment["PATH"],
                               TEST_NODES=nodes, TEST_KUBECTL_LOG=str(log),
                               PUBLIC_URL="https://example.invalid", RELEASE_TAG="deploy-test")
            result = subprocess.run(["bash", "-c", gate], env=environment,
                                    capture_output=True, text=True, timeout=15)
            calls = log.read_text().splitlines()
        return result, calls

    def test_um_no_pronto_esgota_tentativas_e_falha_antes_da_proxima_etapa(self):
        result, calls = self.run_gate("server Ready control-plane 1m v1.35.10+k3s1")
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("NEXT_STAGE", result.stdout)
        self.assertNotIn("wait", calls)
        self.assertEqual(calls.count("get"), 120)

    def test_dois_nos_prontos_permitidos_antes_da_proxima_etapa(self):
        result, calls = self.run_gate("server Ready control-plane 1m v1.35.10+k3s1\nworker Ready <none> 1m v1.35.10+k3s1")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("NEXT_STAGE", result.stdout)
        self.assertEqual(calls, ["get", "wait"])


if __name__ == "__main__":
    unittest.main()
