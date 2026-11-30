"""Contrato do configurador: credenciais privadas, estáveis e sem saída sensível."""
import os
from pathlib import Path
import stat
import subprocess
import sys
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().parents[1] / "configurar-env.py"
REQUIRED = (
    "JWT_SECRET", "POSTGRES_ADMINISTRATIVA_PASSWORD", "POSTGRES_ESCOLAR_PASSWORD",
    "POSTGRES_USUARIOS_PASSWORD", "POSTGRES_NOTIFICACAO_PASSWORD", "GRAFANA_ADMIN_PASSWORD",
)


class ConfigurarEnvTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.env = self.root / ".env"

    def run_script(self, *args):
        return subprocess.run([sys.executable, str(SCRIPT), "--output", str(self.env), *args],
                              capture_output=True, text=True, check=False)

    def values(self):
        return dict(line.split("=", 1) for line in self.env.read_text().splitlines()
                    if line and not line.startswith("#"))

    def write_env(self, **overrides):
        values = {key: "apenas-teste-" + key + "-012345678901234567890123456789" for key in REQUIRED}
        values.update(overrides)
        self.env.write_text("\n".join(f"{key}={value}" for key, value in values.items()) + "\n")
        return values

    def test_gera_campos_privados_distintos_sem_imprimir_e_preserva_na_reexecucao(self):
        result = self.run_script()
        self.assertEqual(result.returncode, 0, result.stderr)
        values = self.values()
        self.assertEqual(set(values), set(REQUIRED))
        self.assertEqual(len(set(values.values())), len(REQUIRED))
        self.assertTrue(all(len(value) >= 32 for value in values.values()))
        for value in values.values():
            self.assertNotIn(value, result.stdout + result.stderr)
        before = self.env.read_bytes()
        self.assertEqual(self.run_script().returncode, 0)
        self.assertEqual(self.env.read_bytes(), before)
        if os.name != "nt":
            self.assertEqual(stat.S_IMODE(self.env.stat().st_mode), 0o600)

    def test_campo_ausente_ou_vazio_falha_sem_recriar_arquivo(self):
        for contents in ("JWT_SECRET=NAO_DIVULGAR\n", "\n".join(f"{k}=" for k in REQUIRED)):
            with self.subTest(contents=bool(contents)):
                self.env.write_text(contents)
                result = self.run_script()
                self.assertNotEqual(result.returncode, 0)
                self.assertTrue(result.stderr.startswith("Erro:"), result.stderr)
                self.assertEqual(self.env.read_text(), contents)
                self.assertNotIn("NAO_DIVULGAR", result.stdout + result.stderr)

    def test_linha_invalida_ou_expansao_nao_e_executada_nem_revelada(self):
        for value in ("$(NAO_EXECUTAR)", "${OUTRA_VARIAVEL}", "valor com espacos"):
            with self.subTest(value=value):
                self.write_env(POSTGRES_ESCOLAR_PASSWORD=value)
                result = self.run_script()
                self.assertNotEqual(result.returncode, 0)
                self.assertTrue(result.stderr.startswith("Erro:"), result.stderr)
                self.assertNotIn(value, result.stdout + result.stderr)
        self.env.write_text("NAO_REVELAR_ISTO\n")
        result = self.run_script()
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("NAO_REVELAR_ISTO", result.stdout + result.stderr)

    def test_jwt_curto_e_chaves_duplicadas_falham(self):
        self.write_env(JWT_SECRET="curto")
        self.assertNotEqual(self.run_script().returncode, 0)
        self.write_env()
        with self.env.open("a") as target:
            target.write("JWT_SECRET=NAO_REVELAR\n")
        result = self.run_script()
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("NAO_REVELAR", result.stdout + result.stderr)

    def test_converte_seis_arquivos_kubernetes_idempotentes_com_valores_corretos(self):
        expected = self.write_env()
        directory = self.root / ".secrets"
        result = self.run_script("--kubernetes-dir", str(directory))
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(len(list(directory.glob("*.env"))), 6)
        snapshots = {path.name: path.read_bytes() for path in directory.glob("*.env")}
        for short, db in (("administrativa", "gestao_administrativa"), ("escolar", "gestao_escolar"),
                          ("usuarios", "usuarios"), ("notificacao", "notificacao")):
            contents = (directory / f"postgres-{short}.env").read_text()
            self.assertIn(f"POSTGRES_DB={db}\n", contents)
            self.assertIn(f"POSTGRES_USER={db}\n", contents)
            self.assertIn(f"POSTGRES_PASSWORD={expected['POSTGRES_' + short.upper() + '_PASSWORD']}\n", contents)
        self.assertEqual((directory / "jwt.env").read_text(), f"JWT_SECRET={expected['JWT_SECRET']}\n")
        self.assertIn(f"GF_SECURITY_ADMIN_PASSWORD={expected['GRAFANA_ADMIN_PASSWORD']}\n",
                      (directory / "grafana.env").read_text())
        self.assertEqual(self.run_script("--kubernetes-dir", str(directory)).returncode, 0)
        for path in directory.glob("*.env"):
            self.assertEqual(path.read_bytes(), snapshots[path.name])
            if os.name != "nt":
                self.assertEqual(stat.S_IMODE(path.stat().st_mode), 0o600)
        for value in expected.values():
            self.assertNotIn(value, result.stdout + result.stderr)

    def test_divergencia_nao_sobrescreve_nem_cria_parcialmente(self):
        self.write_env()
        directory = self.root / ".secrets"
        directory.mkdir()
        target = directory / "jwt.env"
        target.write_text("JWT_SECRET=VALOR_ANTIGO_NAO_REVELAR\n")
        result = self.run_script("--kubernetes-dir", str(directory))
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(target.read_text(), "JWT_SECRET=VALOR_ANTIGO_NAO_REVELAR\n")
        self.assertEqual(list(directory.iterdir()), [target])
        self.assertNotIn("VALOR_ANTIGO_NAO_REVELAR", result.stdout + result.stderr)

    def test_aspas_simples_e_comentarios_sao_aceitos_sem_interpolacao(self):
        values = self.write_env()
        self.env.write_text("# Configuracao privada\n" + "\n".join(f"{k}='{v}'" for k, v in values.items()))
        self.assertEqual(self.run_script().returncode, 0)


if __name__ == "__main__":
    unittest.main()
