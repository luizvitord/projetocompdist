# Azure CI/CD Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans.

**Goal:** Reutilizar a entrega aprovada em duas VMs Azure sem mudar a master.
**Architecture:** ARM + Azure CLI provisionam VMs/K3s; Managed Run Command transfere
segredos protegidos; Caddy fornece HTTPS; o reconciliador existente instala releases.
**Tech Stack:** Python stdlib, ARM JSON, PowerShell 5.1, Ubuntu 24.04, K3s, Caddy.
**Spec:** `docs/superpowers/specs/2026-11-29-azure-cicd-design.md`.

## Global Constraints

- Branch `feat/aws-cicd`, PR existente, nenhum merge.
- Free Trial com spending limit On, sem upgrade ou novas proteções da aplicação.
- K3s v1.35.10+k3s1, Caddy v2.11.9, imagens da aplicação por digest.
- Reutilizar o contrato dos bundles `k8s/overlays/aws`.
- Segredos não aparecem em código, logs, argumentos ou customData.

## Review Focus

1. Subscription/tenant ou oferta incorretos devem impedir mutação.
2. Quota regional/família insuficiente e SKU restrito devem impedir criação.
3. Run Command provisionado mas não executado não equivale a sucesso.
4. Reinstalação deve preservar os segredos existentes e recusar divergência.
5. Falha parcial não pode permitir exclusão de resource group alheio.

### Task 1: Infraestrutura e operação Azure

**Files:** `infra/azure/manage.py`, `template.json`, `bootstrap-node.sh`,
`gerenciar.ps1`, `tests/test_manage.py`, `.gitignore`, `docs/AZURE.md`.

**Interfaces:** `validate_subscription(details, subscription, tenant)`,
`validate_capacity(sku, usages)`, `command_payload(script, protected, location)`,
`command_result(response)`; gerenciador check/provision/status/install/start/stop/delete.

- [x] Criar testes de recusa de conta/plano/quota e contrato de execução/segredos.
- [x] Executar testes e confirmar falha antes da implementação.
- [x] Implementar gerenciador, template ARM e bootstrap dos nós/HTTPS.
- [x] Testar guards, Run Command e preservação de arquivos; validar shell e PS.
- [x] Documentar conta gratuita, login isolado, operações e limitações; commit.

### Task 2: Integrar CI e documentação

**Files:** `.github/workflows/ci-cd.yml`, `README.md`, `k8s/README.md`,
`docs/CI-CD.md`, `docs/DEPLOY-APP.md`.

- [x] Incluir testes Azure no job de contratos e ajustar linguagem para ambos provedores.
- [x] Executar testes de scripts/AWS/Azure, actionlint, renderização Kustomize.
- [x] Revisão independente do diff, corrigir achados concretos e commit.
- [x] Publicar branch autorizada, atualizar PR e verificar Actions/release (push 46333171546 e PR 46333177374 aprovados; release 37c4aef publicada).

### Task 3: Validar a implantação real (depende da conta do usuário)

- [x] Login isolado e conferência explícita de Free Trial/spending limit/quotas/SKU.
- [x] Validar ARM, provisionar grupo dedicado e instalar server/worker.
- [x] Instalar release aprovada, validar HTTPS/login/WebSocket, Kafka e réplicas.
- [x] Registrar URL/commit/estado, operação do timer e procedimentos de encerramento.

Estado em 29/11/2026: infraestrutura e aplicação publicadas. Nenhum merge na master.
O timer está ativo; atualização automática estável aguarda publicação pela master.
Uma conexão interrompida durante GET de polling foi diagnosticada nos logs da CLI;
não houve falha de instalação da aplicação (Run Command Succeeded, exitCode 0).
O GET transitório agora tem tentativas limitadas, sem repetir PUT. A limpeza do recurso
temporário aguarda ARM e não transforma execução bem-sucedida em falha de instalação.

Validação local: 23 testes Azure, 28 do reconciliador/AWS e 28 de configuração/CI passaram.
Bash/JSON, schemas ARM/Traefik e Caddy validate passaram; actionlint 1.7.12 e
renderização Kustomize passaram. Revisão independente corrigiu stop após ARM parcial.

Conta autenticada: FreeTrial Enabled, spendingLimit On. Catálogo/quota confirmaram
eastus/Standard_D2as_v4; cada VM 2 vCPU/8 GiB. Consultas REST evitam a demora do
list-skus da CLI. Registro de provedores e quotas numéricas como strings cobertos.

Release inicial: 37c4aef31cd4b7ae2c6f28d4a74a40809701cb6b.
URL: https://distrischool-5cd3c16656.eastus.cloudapp.azure.com.
Dois nós Ready, 20 pods Ready sem reinícios, cinco PVCs Bound, cinco HPAs com métricas,
10/10 alvos Prometheus disponíveis e Grafana saudável. Smoke de cadastro sintético
confirmou notificação REST + duas conexões WSS em 2,73 s; cadastro removido ao final.

Na observação prolongada, Grafana foi expulso por ultrapassar o emptyDir de 256 MiB.
Limite ajustado para 1 GiB no manifesto; validar estabilidade após aplicar a release final.

Falhas externas no CI: download do Wrapper esgotou as três tentativas no build do gateway;
outro build recebeu HTTP 429 ao transferir dependências do Maven Central. Gateway passou
a usar a imagem oficial Maven 3.9.16 (mesma versão do Wrapper). Retry limitado reconhece
somente a transferência HTTP 429 do Central, sem repetir testes ou erros de compilação.
