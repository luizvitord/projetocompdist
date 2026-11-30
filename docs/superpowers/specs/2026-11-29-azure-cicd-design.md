# Transplante da demonstração para Azure

29/11/2026. O usuário solicitou migrar a implantação para Azure porque a verificação
da AWS pode terminar depois da apresentação. Este documento adapta o desenho já
implementado de AWS/CI/CD; mantém a branch `feat/aws-cicd`, o PR e a master intacta.

## Escopo preservado

Frontend, cinco serviços Java, quatro PostgreSQL, Kafka, WebSocket, monitoramento,
duas réplicas e Kubernetes continuam iguais. Segredos ficam em `.env` ignorado.
Nenhuma mudança adicional de segurança da aplicação, senha inicial ou migrations.
O CI publica seis imagens por digest e uma release aprovada; o timer do servidor
consulta a release estável a cada cinco minutos. Prévia da branch exige instalação
explícita. Nenhuma credencial de nuvem vai para o GitHub.

## Alternativas e decisão técnica

- **Duas VMs Azure com K3s:** adotada para reaproveitar o bootstrap, volumes locais,
  overlay, releases anteriores e reconciliador. É a adaptação de menor alcance.
- AKS Free: cobra os recursos dos nós e exige adaptar storage, ingresso e o executor
  do CD. O serviço gerenciado pode ser uma evolução, mas não integra este transplante.
- Container Apps/App Service: não preservam a demonstração dos pods/HPA do cluster
  atual sem redesenhar a aplicação e a operação.

A escolha de VMs/K3s é uma decisão de implementação para atender ao prazo, não uma
exigência expressa do usuário. Documentar que K3s na Azure não é AKS e não equivale
à adoção de Terraform/Ansible citada nos documentos acadêmicos.

## Infraestrutura

Resource group exclusivo `distrischool-demo`, template ARM versionado, duas VMs
Ubuntu 24.04 x64 com discos de SO Standard SSD persistentes de 64 GiB. Candidato
inicial: `Standard_D2s_v5`, 2 vCPU/8 GiB cada. Região/SKU só são confirmados após
consultar a assinatura; não reduzir réplicas ou memória automaticamente para caber
em outra quota. Fixar a versão exata da imagem Ubuntu no estado da implantação.

K3s `v1.35.10+k3s1`, labels `distrischool.io/node=server|worker`, mesmo `local-path`.
VNet 10.70.0.0/16, subnet 10.70.1.0/24, server .4 e worker .5. Um IP público Standard
por VM dá saída explícita; o worker não aceita conexões novas da internet. Somente
80/443 do server são públicos. Administração usa Azure Managed Run Command, sem
abrir SSH ou a API Kubernetes. Chave SSH gerada localmente só satisfaz o requisito
da VM e fica em `.azure-state/` ignorado.

Caddy `v2.11.9` no server termina HTTPS no FQDN gratuito retornado pela Public IP.
80/443 ficam no Caddy; Traefik usa NodePort 30880, com ServiceLB desativado. O proxy
aponta para o IP privado do server e preserva WebSocket. Certificados e dados do
cluster ficam no disco persistente. A emissão ACME precisa de validação real.

## Segredos e operação

`--subscription` e `--tenant` obrigatórios. `AZURE_CONFIG_DIR` isolado; recusar conta
divergente, assinatura desativada, oferta diferente de Free Trial ou spending limit
desligado antes de criar/iniciar/instalar. Não oferecer upgrade nem remover limite.
Consultar quotas regional/família e restrições do SKU antes do provisionamento.

Token K3s persistido em arquivo local 0600; transferir token e `.env` somente por
`protectedParameters` do Managed Run Command, com JSON temporário 0600. Nunca em
customData, scripts públicos, logs ou argumentos literais. Não sobrescrever
segredos diferentes em uma reinstalação. Exigir executionState Succeeded e exitCode
zero, não apenas provisioningState Succeeded. Não repetir comandos ainda em curso.

Manter `infra/aws/deploy.py`, bootstrap e `k8s/overlays/aws` compartilhados: esses
arquivos não dependem de serviços AWS e o caminho faz parte do contrato dos bundles
já publicados. Evitar uma renomeação que invalide as releases anteriores.

`stop` desaloca as VMs. Discos e IPs continuam consumindo créditos. `delete` exige
confirmação explícita e só remove resource group com a marca desta implantação;
apagar o grupo destrói os dados. Não usar grupos corporativos/preexistentes.

## Aceitação

Testes locais cobrem assinatura errada, limite ausente/desligado, quota insuficiente,
SKU restrito, segredos protegidos e falha real do Run Command. CI preserva todos os
checks atuais. Após login: validar ARM na Azure, criar, verificar dois nós Ready,
HTTPS/login/WebSocket, eventos Kafka e timer. Só declarar publicação após obter URL
e evidência. Até lá, distinguir código preparado de serviço executando.

## Fontes

- https://learn.microsoft.com/azure/cost-management-billing/manage/spending-limit
- https://learn.microsoft.com/azure/virtual-machines/quotas
- https://learn.microsoft.com/azure/virtual-machines/linux/run-command-managed
- https://learn.microsoft.com/azure/virtual-network/ip-services/default-outbound-access
- https://docs.k3s.io/networking/networking-services
- https://caddyserver.com/docs/automatic-https
