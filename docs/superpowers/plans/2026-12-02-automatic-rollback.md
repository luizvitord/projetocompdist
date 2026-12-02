# Recuperação automática — plano

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans.

**Goal:** recuperar a última release confirmada após falha do deploy.
**Architecture:** checkpoint privado, tentativa persistida, rollback verificado e
quarentena de commits defeituosos no reconciliador existente.
**Tech Stack:** Python stdlib, kubectl/K3s, systemd, GitHub Actions.
**Spec:** ../specs/2026-12-02-automatic-rollback-design.md

## Restrições

Branch `feat/aws-cicd`; sem merge, sem recursos Azure adicionais, sem apagar dados,
sem publicar segredos. Respeitar configuração administrativa e formato legado.

## Pontos de revisão

Apply parcialmente executado; interrupção após apply; retentativa do timer; falha do
rollback; migração do estado sem checkpoint. Cobrir cada um nos testes de regressão.

## Etapa 1 — reconciliador e contrato

- [x] Adicionar testes de falha em `infra/aws/tests/test_rollback.py` e observar RED.
- [x] Implementar checkpoint/recuperação/quarentena em `infra/aws/deploy.py`, mantendo
  `release.json` e `status.json` compatíveis com a operação Azure.
- [x] Cobrir validação do inventário e armazenamento antes de mutações, legado,
  permissões dos arquivos, interrupções e opção CLI de repetição explícita.
- [x] Executar testes AWS, Azure, scripts e renderização real; obter revisão independente.
- [x] Atualizar `docs/DEPLOY-APP.md`, `docs/CI-CD.md`, `docs/AZURE.md` e commit da etapa.

## Etapa 2 — publicação e ativação

- [x] Publicar a branch autorizada e atualizar o PR #8 sem merge. Os checks do PR
  registram o resultado atualizado do CI, incluindo eventual repetição por falha externa de download.
- [x] Instalar código confiável na VM com autenticação renovada e trial verificado,
  sem trocar imagens por uma prévia nem provocar falha no serviço público.
- [x] Confirmar checkpoint, timer, release ativa e smoke; relatar qualquer bloqueio.

Validação em 02/12/2026: 105 testes locais, recuperação de falhas em K3s descartável,
57 recursos no checkpoint da Azure, dois nós e 20 pods prontos, timer ativo e release
`1e19934` reconhecida como `unchanged`. O HTTP 401 inicial do smoke foi diagnosticado
como senha divergente e corrigido com redefinição explicitamente autorizada pelo operador,
sem mudar o código da aplicação. Smoke público, painéis e 10 alvos Prometheus passaram.
