# Demonstração na Azure

Esta alternativa usa duas VMs Ubuntu 24.04 x64 com K3s, preservando os cinco serviços Java,
frontend, quatro PostgreSQL, Kafka, WebSocket e monitoramento. A demonstração usa
`Standard_D2as_v4` (2 vCPU/8 GiB por VM) em `eastus`, combinação disponível na assinatura
Free Trial utilizada. Disponibilidade e quotas variam por assinatura. K3s em VMs não é AKS
nem representa adoção de Terraform/Ansible.

**Estado em 29/11/2026:** demonstração publicada em
[DistriSchool na Azure](https://distrischool-5cd3c16656.eastus.cloudapp.azure.com).
Grupo `distrischool-demo`, dois nós K3s Ready, 20 pods saudáveis e certificado Let's Encrypt.
A branch `feat/aws-cicd` continua separada da master; prévias publicadas pelo CI precisam
ser instaladas explicitamente.

**Atualização em 02/12/2026:** o reconciliador com rollback automático foi instalado e validado
na demonstração Azure, mantendo a release `1e19934`. O checkpoint privado contém 57 recursos,
tem modo `0600` e corresponde à versão ativa; não há tentativa pendente. A unidade do deploy
foi executada novamente e retornou `unchanged`, com timer ativo, dois nós Ready e 20 pods prontos.
O executável instalado corresponde ao código testado no commit `a0cd350`.

Na validação pública passaram portal, login e WebSocket escolar, HTML/assets dos três painéis,
login/dashboard/datasource do Grafana, 10/10 alvos Prometheus, API do Mailpit e WebSockets dos
painéis. O fluxo de recuperação de senha também entregou o e-mail no Mailpit e confirmou o
login após redefinição; a credencial do smoke está no `deploy.env` privado.

Falhas deliberadas foram testadas em K3s descartável: imagem inválida e smoke HTTP reprovado
restauraram a versão anterior, e o commit rejeitado não foi reaplicado. Não foram provocadas
falhas no ambiente público. Resultados do CI e publicação estão nos checks do
[PR #8](https://github.com/luizvitord/projetocompdist/pull/8).

A instalação inicial usou a [release de prévia `37c4aef`](https://github.com/luizvitord/projetocompdist/releases/tag/deploy-37c4aef31cd4b7ae2c6f28d4a74a40809701cb6b),
aprovada no [CI de push](https://github.com/luizvitord/projetocompdist/actions/runs/46333171546)
e [CI do PR](https://github.com/luizvitord/projetocompdist/actions/runs/46333177374).
Foram confirmados HTTPS, login, tela sem divulgação da credencial inicial, cinco HPAs
com métricas, Prometheus com 10/10 alvos disponíveis e Grafana saudável. Um aluno sintético
gerou a mesma notificação persistida no REST e entregue em duas conexões WSS via Kafka;
o aluno foi excluído e a notificação de teste marcada como lida. Essa prova não identifica
em qual réplica cada conexão WebSocket foi atendida.

A observação após a primeira subida revelou expulsões do Grafana por exceder o `emptyDir`
de 256 MiB, mesmo com memória e disco livres nos nós. O limite do volume temporário foi
ajustado para 1 GiB; isso usa o disco já provisionado e não cria um recurso Azure adicional.

## Conta e créditos

Crie uma conta pelo [Azure gratuito](https://azure.microsoft.com/free/) e escolha **Free Trial**.
Para clientes elegíveis, a oferta inclui US$ 200 por 30 dias. Confirme no portal a assinatura,
o crédito restante e a data de expiração. Mantenha o **spending limit ligado**: não faça upgrade
para pagamento conforme uso nem remova o limite para executar esta demonstração. Ao acabar o
crédito ou o prazo, os serviços são desativados. Recursos da demo consomem os créditos; não
confundir esse consumo com as pequenas VMs incluídas na franquia gratuita de 12 meses.
[Oferta](https://learn.microsoft.com/azure/cost-management-billing/manage/create-free-services),
[limite de gastos](https://learn.microsoft.com/azure/cost-management-billing/manage/spending-limit).

O gerenciador exige subscription e tenant explícitos e recusa criação/início/instalação em
assinatura divergente, desativada, fora de Free Trial ou sem spending limit ligado. Consulte
quota regional, quota da família e restrições do SKU antes de provisionar. Quota disponível
não garante capacidade de alocação. Se a região/SKU estiver indisponível, escolha outra combinação
permitida que preserve a capacidade planejada; não reduza automaticamente réplicas ou memória.
[Quotas de VMs](https://learn.microsoft.com/azure/virtual-machines/quotas).

Na consulta de 29/11/2026 ao catálogo de preços, cada `Standard_D2as_v4` Linux em `eastus`
custava US$ 0,096/h: US$ 0,192/h pelas duas VMs, ou US$ 4,608 por 24 horas somente de
computação. Discos, IPs públicos e eventual tráfego são adicionais. Esses recursos consomem
o crédito do trial; consulte o portal para o saldo e consumo efetivos.
[API oficial de preços](https://learn.microsoft.com/rest/api/cost-management/retail-prices/azure-retail-prices).

## Preparar a máquina e autenticar

Execute da raiz do repositório. São necessários Python 3, Azure CLI e `ssh-keygen`.
A CLI oficial suporta Ubuntu 24.04 e Windows; use o executável instalado ou informe seu caminho
em `--az-cli`.
[Instalação da CLI](https://learn.microsoft.com/cli/azure/install-azure-cli).

Exemplo Bash; substitua os dois UUIDs e, se necessário, o caminho da CLI:

```sh
export AZURE_CONFIG_DIR="$PWD/.azure-state/cli"
AZURE_CLI=az
SUBSCRIPTION=00000000-0000-0000-0000-000000000000
TENANT=00000000-0000-0000-0000-000000000000
"$AZURE_CLI" login --tenant "$TENANT" --use-device-code
"$AZURE_CLI" account show --subscription "$SUBSCRIPTION" --output table

args=(--subscription "$SUBSCRIPTION" --tenant "$TENANT"
      --config-dir "$AZURE_CONFIG_DIR" --az-cli "$AZURE_CLI"
      --location eastus --vm-size Standard_D2as_v4 --group distrischool-demo
      --env-file .env.azure)
python3 infra/azure/manage.py check "${args[@]}"
```

Em uma assinatura recém-criada, `check` pode informar que `Microsoft.Compute` ainda
não foi registrado. Habilite os provedores na mesma assinatura e repita a consulta:

```sh
"$AZURE_CLI" provider register --namespace Microsoft.Compute --subscription "$SUBSCRIPTION" --wait
"$AZURE_CLI" provider register --namespace Microsoft.Network --subscription "$SUBSCRIPTION" --wait
python3 infra/azure/manage.py check "${args[@]}"
```

Registrar um provedor não faz upgrade do trial. `provision` também registra esses
provedores antes de consultar quotas e criar recursos.

`AZURE_CONFIG_DIR` isola a configuração e autenticação desta demo. O padrão do gerenciador é
`.azure-state/cli`; mantenha login e gerenciador no mesmo diretório. Não compartilhe essa pasta.
No Windows, o wrapper usa Python disponível como `python`. O mesmo fluxo em PowerShell começa com:

```powershell
$env:AZURE_CONFIG_DIR = Join-Path $PWD '.azure-state/cli'
$subscription = '00000000-0000-0000-0000-000000000000'
$tenant = '00000000-0000-0000-0000-000000000000'
az login --tenant $tenant --use-device-code
$opcoes = @{ Subscription=$subscription; Tenant=$tenant; ConfigDir=$env:AZURE_CONFIG_DIR; Regiao='eastus'; VmSize='Standard_D2as_v4' }
./infra/azure/gerenciar.ps1 -Acao check @opcoes
```

O wrapper aceita `-AzCli`, `-Regiao`, `-VmSize`, `-Grupo` e `-EnvFile` equivalentes aos argumentos
Python. Informe região e SKU explicitamente: os defaults dos scripts continuam sendo os
candidatos iniciais `eastus2`/`Standard_D2s_v5`. Use `-Acao provision`, depois
`-Acao install -ReleaseTag deploy-<SHA completo>`; para
excluir, use `-Acao delete -ConfirmarExclusao`, sempre com `@opcoes`.
[Configuração isolada](https://learn.microsoft.com/cli/azure/azure-cli-configuration).

Gere o arquivo privado antes da instalação:

```sh
python3 scripts/configurar-env.py --output .env.azure
```

`.env.azure` é o padrão de `--env-file` e contém as seis variáveis de aplicação. Preserve as
credenciais de volumes já existentes; veja [AMBIENTE](AMBIENTE.md). O token K3s, chave SSH e estado
local ficam em `.azure-state/`, ignorado pelo Git. Não copie esses arquivos para o GitHub.

## Criar e instalar

O resource group deve ser exclusivo da demo. O template ARM cria rede, duas VMs com discos de
SO Standard SSD persistentes de 64 GiB e IPs públicos Standard para saída explícita. A imagem
Ubuntu é fixada por versão no estado. Somente 80/443 do servidor recebem conexões públicas;
a administração usa Azure Managed Run Command. O worker não recebe conexões novas da internet.

```sh
# Somente infraestrutura ARM; ainda não instala K3s nem a aplicação.
python3 infra/azure/manage.py provision "${args[@]}"

# Instala server, worker e a release explícita já aprovada pelo CI.
python3 infra/azure/manage.py install "${args[@]}" \
  --release-tag deploy-0123456789abcdef0123456789abcdef01234567
python3 infra/azure/manage.py status "${args[@]}"
```

Substitua a tag pelo SHA completo de uma release existente com `release.json` e `deploy.tar.gz`.
A tag acima é ilustrativa. `install` usa K3s `v1.35.10+k3s1` e Caddy `v2.11.9`.
O token e `.env` são enviados por `protectedParameters` do Managed Run Command; não vão em
customData, bundle, logs ou argumentos literais. Reinstalações preservam os segredos existentes
e recusam valores diferentes. Execução de Run Command só conta como sucesso com
`executionState=Succeeded` e `exitCode=0`.
Se a conexão da CLI cair durante o polling, apenas o GET é repetido, até três falhas
transitórias consecutivas. O PUT que dispara a instalação nunca é reenviado automaticamente.
Uma falha ao limpar o recurso temporário depois do sucesso gera aviso; confira o comando
indicado antes de repetir a instalação.
[Run Command](https://learn.microsoft.com/azure/virtual-machines/linux/run-command-managed).

## HTTPS, dados e entrega contínua

O hostname retornado em `dnsSettings.fqdn` da Public IP dispensa compra de domínio. Caddy obtém
e renova o certificado ACME; isso exige DNS resolvendo para o servidor e acesso público às portas
80/443. A emissão foi confirmada nesta demonstração e deve ser conferida em uma nova implantação.
Caddy encaminha ao IP privado do
servidor na porta 30880, do Traefik configurado como NodePort, com ServiceLB desativado.
Portal, `/api` e `/ws` permanecem na mesma origem HTTPS. A URL pública também configura CORS e
links de recuperação de senha.
[DNS da Public IP](https://learn.microsoft.com/azure/virtual-network/ip-services/public-ip-addresses),
[HTTPS do Caddy](https://caddyserver.com/docs/automatic-https).

O overlay `k8s/overlays/aws` e os arquivos compartilhados de deploy/bootstrap em `infra/aws/`
continuam com esses nomes para aceitar bundles já publicados. Eles preservam duas réplicas
iniciais por serviço Java e frontend. PostgreSQL e Kafka usam `local-path` no nó
`distrischool.io/node=server`; o outro nó recebe `distrischool.io/node=worker`. Os dados sobrevivem
a deploys e à desalocação das VMs, mas não à exclusão dos discos. Isso não dá alta disponibilidade
aos bancos, ao Kafka ou ao plano de controle.

A instalação habilita o timer, que consulta releases estáveis a cada cinco minutos.
Prévias da branch exigem `--release-tag` e não são promovidas automaticamente. Enquanto só houver
prévias, a consulta `latest` pode retornar 404; essa falha não desfaz a instalação explícita.
A atualização automática depende de uma release estável publicada pelo fluxo da master.
A publicação do CI não inclui credenciais Azure. Veja [CI/CD](CI-CD.md) e [deploy, smoke e rollback](DEPLOY-APP.md).

Com o reconciliador atualizado no host, uma falha de apply, rollout ou smoke dispara a restauração
do checkpoint privado da última release confirmada, seguida de novo rollout e smoke. O commit
falho fica em quarentena; interrupções são recuperadas antes da consulta ao GitHub. Se o próprio
rollback falhar, `rollback_failed` mantém a recuperação pendente e impede novas versões. A
primeira implantação não tem versão anterior. O mecanismo preserva imagens/manifests, mas não
reverte SQL, eventos nem dados, e não garante recuperação diante de falha do cluster ou migrations
incompatíveis. O checkpoint `last-good.json` contém Secrets, usa modo `0600` e não deve ser impresso
ou compartilhado. Consulte os guardrails e a repetição explícita em [Deploy da aplicação](DEPLOY-APP.md).

## Operar e encerrar

### Abrir Grafana, Prometheus e Mailpit pelo domínio

Após uma instalação saudável, habilite as interfaces com o mesmo login pessoal da CLI:

```sh
python3 infra/azure/manage.py admin-access "${args[@]}"
```

No Windows: `./infra/azure/gerenciar.ps1 -Acao admin-access @opcoes`.
Isso configura o Caddy já instalado e ajusta os caminhos dos três serviços:

- `https://<hostname-da-demo>/grafana/`
- `https://<hostname-da-demo>/prometheus/`
- `https://<hostname-da-demo>/mailpit/`

O navegador solicita **usuário `admin`** e a senha **`GRAFANA_ADMIN_PASSWORD`** do
`.env.azure` privado usado na implantação. O login próprio do Grafana usa a mesma
credencial. A autenticação do proxy também protege APIs, assets e WebSocket desses
painéis. O Mailpit recebe os emails de demonstração, inclusive links de redefinição
de senha; não encaminha mensagens para caixas reais.

O comando lê a senha somente na VM e salva apenas um hash bcrypt no Caddy, em arquivo
restrito ao administrador e ao serviço. Não abre portas nem cria recursos Azure. Os
Services continuam ClusterIP e não há Ingress administrativo alternativo. A aplicação,
o login e o WebSocket escolar continuam usando os caminhos existentes.

`ADMIN_INTERFACES=true`, em `/etc/distrischool/deploy.env`, faz o reconciliador gerar
os ajustes dos três painéis a cada deploy, inclusive ao aplicar bundles anteriores.
O timer continua acompanhando as releases estáveis da master. `admin-access` atualiza
o código confiável do reconciliador via Run Command e reaplica o commit instalado;
não depende de promover imagens da branch. Os bootstraps preservam essa configuração.
Compose e Minikube mantêm seus acessos locais.

Para instalar a atualização de rollback no ambiente existente, renove o login pessoal com o
mesmo `AZURE_CONFIG_DIR`, tenant e assinatura, confira `check` e execute o `admin-access` acima
a partir do checkout revisado que contém o novo reconciliador. Essa operação existente envia
`deploy.py` por Run Command e reaplica a release instalada; o bundle publicado pelo CI não contém
esse executável. Confirme o resultado do comando, os rollouts e o smoke antes de declarar a
proteção ativa. Não provoque falhas no ambiente público para demonstrar rollback.

O Caddy resolve os ClusterIPs na habilitação. Se um Service for excluído/recriado,
repita `admin-access`. Em falha de validação/rollout, o comando preserva as rotas
públicas anteriores; a configuração desejada de subpaths permanece no reconciliador
para retomada. Confira os pods antes de repetir. Não edite ou publique o `.env.azure`.

### Desligar ou remover a demonstração

Reutilize os mesmos argumentos de assinatura, diretório, grupo e localização:

```sh
python3 infra/azure/manage.py status "${args[@]}"
python3 infra/azure/manage.py stop "${args[@]}"
python3 infra/azure/manage.py start "${args[@]}"
# Destrutivo: remove o grupo da demo, discos e dados.
python3 infra/azure/manage.py delete "${args[@]}" --confirm-delete
```

`stop` desaloca as VMs; discos e IPs permanecem e continuam consumindo créditos. `start` volta
a ligar os recursos existentes, sem substituir a instalação por uma nova release. `delete`
exige confirmação e a marca de propriedade da demo no resource group. Nunca use um grupo
compartilhado ou corporativo. Preserve o estado local até concluir a operação e conferir o portal.

## Verificação e diagnóstico

Os testes locais não fazem chamadas de criação na Azure:

```sh
python3 -m unittest discover -s infra/azure/tests -v
python3 -m unittest discover -s infra/aws/tests -v
```

Após a instalação real, confirme dois nós Ready, rollouts concluídos, certificado HTTPS válido,
login e WebSocket autenticado; valide também uma notificação originada em evento Kafka. O smoke
do reconciliador cobre HTML/login/STOMP, mas não substitui essa verificação do fluxo Kafka.
Não rode o E2E completo contra o ambiente público: ele cria dados e interrompe serviços.

Se `check` recusar a conta, confira UUIDs, tenant, oferta e spending limit. Se a alocação falhar,
confira quotas e restrições/capacidade da região. Para falha de HTTPS, confira FQDN, DNS e portas
80/443, além da execução do Caddy. Uma operação ARM concluída não comprova sucesso de K3s, da
aplicação ou do Run Command; confira os respectivos resultados antes de anunciar a URL.
