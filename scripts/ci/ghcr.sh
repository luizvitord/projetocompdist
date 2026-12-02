#!/usr/bin/env bash
# Repete somente operações de registro em falhas temporárias, nunca builds/testes.
set -euo pipefail
operation=${1:-}
case "$operation" in
  login)
    if [ "$#" -ne 1 ] || [ -z "${GHCR_TOKEN:-}" ] || [ -z "${GITHUB_ACTOR:-}" ]; then
      printf '%s\n' 'Login exige GHCR_TOKEN e GITHUB_ACTOR no ambiente.' >&2
      exit 2
    fi
    ;;
  push|inspect)
    if [ "$#" -ne 2 ] || [[ "$2" != ghcr.io/* ]]; then
      printf '%s\n' 'Informe uma referência de imagem do ghcr.io.' >&2
      exit 2
    fi
    image=$2
    ;;
  *) printf '%s\n' 'Uso: ghcr.sh login | push IMAGEM | inspect IMAGEM' >&2; exit 2 ;;
esac

run_operation() {
  case "$operation" in
    # O token precisa ser reenviado pelo stdin a cada tentativa; nunca vira argumento.
    login) printf '%s' "$GHCR_TOKEN" | docker login ghcr.io --username "$GITHUB_ACTOR" --password-stdin ;;
    push) docker push "$image" ;;
    inspect) docker manifest inspect "$image" ;;
  esac
}

log=$(mktemp)
trap 'rm -f "$log"' EXIT
for attempt in 1 2 3 4; do
  printf 'GHCR (%s): tentativa %s/4.\n' "$operation" "$attempt" >&2
  if run_operation >"$log" 2>&1; then
    cat "$log"
    exit 0
  else
    status=$?
    cat "$log" >&2
  fi

  # Permissão, referência ou certificado inválido exigem correção, não repetição.
  if [ "$attempt" -eq 4 ] ||
    grep -Eiq 'unauthorized|denied|forbidden|authentication required|manifest unknown|name unknown|no such manifest|tag does not exist|invalid reference format|x509' "$log" ||
    ! grep -Eiq '(^|[[:space:]:])(unexpected )?EOF([[:space:]]|$)|connection reset by peer|connection timed out|TLS handshake timeout|i/o timeout|context deadline exceeded|Client\.Timeout exceeded|unexpected (HTTP )?status.*[^0-9](429|500|502|503|504)([^0-9]|$)' "$log"; then
    exit "$status"
  fi
  delay=$((10 * 2 ** (attempt - 1)))
  printf 'Falha temporária no registro; nova tentativa em %s segundos.\n' "$delay" >&2
  sleep "$delay"
done
