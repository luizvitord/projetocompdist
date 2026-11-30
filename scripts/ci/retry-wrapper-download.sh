#!/usr/bin/env bash
# Repete somente falhas conhecidas de download do Maven Wrapper ou HTTP 429 do Central.
# Não usar para testes: erros de compilação e outras falhas saem imediatamente.
set -euo pipefail
if [ "$#" -eq 0 ]; then
  printf '%s\n' 'Informe o comando de build.' >&2
  exit 2
fi
log=$(mktemp)
trap 'rm -f "$log"' EXIT
for attempt in 1 2 3; do
  if "$@" 2>&1 | tee "$log"; then
    exit 0
  else
    status=${PIPESTATUS[0]}
  fi
  if [ "$attempt" -eq 3 ] || ! {
    grep -Fq 'wget: Failed to fetch https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/' "$log" ||
    grep -Eq 'Could not transfer artifact.*\(https://repo\.maven\.apache\.org/maven2/?\).*status code: 429([,[:space:]]|$)' "$log"
  }; then
    exit "$status"
  fi
  printf 'Download do Maven falhou; nova tentativa %s/3.\n' "$((attempt + 1))" >&2
  sleep "$((attempt * 5))"
done
