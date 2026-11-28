#!/usr/bin/env python3
"""Cria/valida o .env e prepara arquivos privados para o SecretGenerator do Kubernetes."""
import argparse
import os
from pathlib import Path
import re
import secrets
import sys

REQUIRED = (
    "JWT_SECRET", "POSTGRES_ADMINISTRATIVA_PASSWORD", "POSTGRES_ESCOLAR_PASSWORD",
    "POSTGRES_USUARIOS_PASSWORD", "POSTGRES_NOTIFICACAO_PASSWORD", "GRAFANA_ADMIN_PASSWORD",
)
# Subconjunto literal comum ao Compose, PowerShell e SecretGenerator. Nada é executado/expandido.
LITERAL = re.compile(r"[A-Za-z0-9_./+:=@%\-]+")


def read_env(path):
    values = {}
    for number, raw in enumerate(path.read_text(encoding="utf-8-sig").splitlines(), 1):
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        key, sep, value = line.partition("=")
        key, value = key.strip(), value.strip()
        if not sep or not re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", key):
            raise ValueError(f"Linha {number} inválida no arquivo de ambiente.")
        if key in values:
            raise ValueError(f"Variável duplicada na linha {number} do arquivo de ambiente.")
        if len(value) >= 2 and value[0] in "\"'" and value[-1] == value[0]:
            value = value[1:-1]
        values[key] = value
    missing = [key for key in REQUIRED if not values.get(key)]
    if missing:
        raise ValueError("Defina as variáveis obrigatórias: " + ", ".join(missing))
    for key in REQUIRED:
        if not LITERAL.fullmatch(values[key]):
            raise ValueError(f"{key}: use um valor literal sem espaços, escapes ou expansão de variáveis.")
    if len(values["JWT_SECRET"].encode("utf-8")) < 32:
        raise ValueError("JWT_SECRET deve ter pelo menos 32 bytes para HS256.")
    return values


def private_write_new(path, content):
    # O_EXCL impede trocar silenciosamente credenciais de uma implantação já existente.
    descriptor = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, "w", encoding="utf-8", newline="\n") as target:
        target.write(content)


def private_mode(path):
    if os.name != "nt":
        path.chmod(0o600)


def ensure_env(path):
    path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
    if not path.exists():
        content = "# Credenciais privadas. Nao versione nem compartilhe este arquivo.\n"
        content += "".join(f"{key}={secrets.token_urlsafe(48)}\n" for key in REQUIRED)
        try:
            private_write_new(path, content)
        except FileExistsError:
            # Outra execução ganhou a corrida; validar e preservar o arquivo dela.
            pass
    values = read_env(path)
    private_mode(path)
    return values


def kubernetes_contents(values):
    result = {}
    for short, database in (("administrativa", "gestao_administrativa"),
                            ("escolar", "gestao_escolar"), ("usuarios", "usuarios"),
                            ("notificacao", "notificacao")):
        result[f"postgres-{short}.env"] = (
            f"POSTGRES_DB={database}\nPOSTGRES_USER={database}\n"
            f"POSTGRES_PASSWORD={values['POSTGRES_' + short.upper() + '_PASSWORD']}\n"
        )
    result["jwt.env"] = f"JWT_SECRET={values['JWT_SECRET']}\n"
    result["grafana.env"] = (
        "GF_SECURITY_ADMIN_USER=admin\n"
        f"GF_SECURITY_ADMIN_PASSWORD={values['GRAFANA_ADMIN_PASSWORD']}\n"
    )
    return result


def write_kubernetes(directory, values):
    contents = kubernetes_contents(values)
    # Verifica todas as divergências antes de criar qualquer arquivo. Não rotaciona secrets/dados.
    for name, expected in contents.items():
        path = directory / name
        if path.exists() and path.read_text(encoding="utf-8") != expected:
            raise ValueError(f"O arquivo {name} já existe e diverge do .env; nenhuma credencial foi sobrescrita.")
    directory.mkdir(parents=True, exist_ok=True, mode=0o700)
    for name, expected in contents.items():
        path = directory / name
        if not path.exists():
            private_write_new(path, expected)
        private_mode(path)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=Path(__file__).resolve().parents[1] / ".env",
                        help="Arquivo .env privado; só é criado se não existir.")
    parser.add_argument("--kubernetes-dir", type=Path,
                        help="Diretório dos seis arquivos .env privados usados pelo SecretGenerator.")
    args = parser.parse_args()
    try:
        values = ensure_env(args.output)
        if args.kubernetes_dir:
            write_kubernetes(args.kubernetes_dir, values)
    except (ValueError, OSError) as error:
        # Erros de validação contêm nomes/campos, nunca o conteúdo do arquivo.
        detail = str(error) if isinstance(error, ValueError) else "Não foi possível acessar os arquivos privados."
        print(f"Erro: {detail}", file=sys.stderr)
        return 1
    print("Arquivo de ambiente validado; credenciais existentes preservadas.")
    if args.kubernetes_dir:
        print("Arquivos privados do Kubernetes preparados.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
