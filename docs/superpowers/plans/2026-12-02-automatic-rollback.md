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

- [ ] Publicar a branch autorizada e atualizar/abrir PR sem merge; conferir CI.
- [ ] Instalar código confiável na VM com autenticação renovada e trial verificado,
  sem trocar imagens por uma prévia nem provocar falha no serviço público.
- [ ] Confirmar checkpoint, timer, release ativa e smoke; relatar qualquer bloqueio.
