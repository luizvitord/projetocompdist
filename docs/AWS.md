# AWS: implantação temporária do DistriSchool

A demo usa duas EC2 `m7i-flex.large` (2 vCPU/8 GiB cada) em Ohio (`us-east-2`), K3s
`v1.35.10+k3s1`, volumes EBS gp3 de 40 GiB por nó e CloudFront com domínio HTTPS próprio da AWS.
Não há EKS, RDS, MSK, domínio comprado ou criação automática de novas EC2. O tráfego do navegador
é HTTPS; CloudFront encaminha HTTP à origem, limitada pelo security group à lista gerenciada de
origens CloudFront. API, frontend e WebSocket compartilham a mesma URL.

PostgreSQL e Kafka têm PVCs `local-path`, vinculados ao nó server. Desligar/reiniciar EC2 preserva
os volumes; excluir a stack apaga os dados. O cluster demonstra recriação de pods, mas não é uma
solução de alta disponibilidade de banco, Kafka ou control plane. O HPA distribui pods dentro da
capacidade das duas máquinas: não cria máquinas nem garante todos os serviços simultaneamente no máximo.

## Requisitos

- AWS CLI v2 recente (testado 2.42.5), Python 3.9+ e perfil pessoal autenticado.
- Conta no **Free plan**, ativa e com créditos; os scripts não fazem upgrade.
- Permissões CloudFormation, EC2/VPC, IAM para instance profile, SSM e CloudFront.
- VPC padrão com subnet pública. O script descobre a AMI oficial Amazon Linux 2023.
- GitHub Actions aprovado e uma release pública `deploy-<SHA completo>` com seis imagens GHCR públicas.

Use um perfil exclusivo para esta conta. Se utilizar arquivos AWS isolados, preserve as variáveis
`AWS_CONFIG_FILE`, `AWS_SHARED_CREDENTIALS_FILE` e `AWS_LOGIN_CACHE_DIRECTORY` na mesma sessão.
Não copie credenciais AWS para `.env`, GitHub, imagens ou arquivos versionados. O acesso via navegador
é temporário; renove com `aws login --profile distrischool --region us-east-2` quando necessário.

## Criar e publicar

Na raiz do repositório, PowerShell 5.1/7:

```powershell
./scripts/configurar-env.ps1 -OutputPath .env.aws
./infra/aws/gerenciar.ps1 -Acao check -Perfil distrischool -Conta 455012390303
./infra/aws/gerenciar.ps1 -Acao provision -Perfil distrischool -Conta 455012390303
./infra/aws/gerenciar.ps1 -Acao status -Perfil distrischool -Conta 455012390303
```

`provision` valida a conta/plano e o template, grava `.env.aws` em um parâmetro SSM **Standard
SecureString** e cria a stack `distrischool-demo`. O arquivo não é enviado em texto aos logs,
UserData ou releases. O parâmetro é lido no nó para `/etc/distrischool/app.env`, usado para gerar
os seis Secrets. Divergências com credenciais já existentes interrompem a operação; não há rotação
silenciosa. Guarde `.env.aws` em local privado: ele não está no Git. A senha inicial do administrador
da aplicação continua a da migration; somente a dica da tela de login foi retirada.

Aguarde `CREATE_COMPLETE` (CloudFront pode levar vários minutos). Então use a tag do commit que
passou no CI:

```powershell
./infra/aws/gerenciar.ps1 -Acao install -Perfil distrischool -Conta 455012390303 -ReleaseTag deploy-SHA_COMPLETO
```

O bootstrap via SSM aguarda os dois nós, instala o reconciliador, aplica a release, verifica
rollouts e executa smoke de frontend, login e STOMP/WebSocket. Não executa o E2E destrutivo na AWS.
Instala um timer de cinco minutos, com credenciais Kubernetes limitadas ao namespace. Veja o
protocolo e rollback em [DEPLOY-APP.md](DEPLOY-APP.md) e o pipeline em [CI-CD.md](CI-CD.md).

Antes do merge, a branch publica uma **prerelease** aplicada explicitamente pelo comando acima.
O timer acompanha somente releases estáveis `latest`, publicadas após os checks da `master`.
Se ainda não existir uma release estável, a consulta automática pode registrar falha de download;
a prévia aplicada continua rodando. O merge é uma ação separada e não é feito pelos scripts.

No Linux, use o mesmo gerenciador Python:

```sh
python3 infra/aws/manage.py status --profile distrischool --account-id 455012390303
```

## Custos e encerramento

Valores verificados em 28/11/2026: duas EC2 custam juntas **US$ 0,19152/h**, aproximadamente
**US$ 4,60/dia**. Acrescentam-se 80 GiB gp3, dois IPv4 e eventual tráfego/CloudFront. A ordem de
grandeza é **US$ 5,05/dia ligado, antes de tráfego**, sem considerar descontos adicionais. Os
valores são consumo dos créditos, não promessa de duração do saldo. Consulte o saldo com `check`.

Permanecer no Free plan é requisito: conforme a [AWS](https://aws.amazon.com/free/free-tier-faqs/),
a conta é suspensa quando os créditos ou o prazo acabam, sem migração automática para Paid.
Não ative upgrades/advanced features para contornar restrições. Não foram adicionados WAF,
lista de IPs de usuários, novos limites de API/WebSocket, MFA ou desligamento automático por saldo.

```powershell
# Entre ensaios: preserva dados; EBS e o IPv4 reservado continuam consumindo créditos.
./infra/aws/gerenciar.ps1 -Acao stop -Perfil distrischool -Conta 455012390303
./infra/aws/gerenciar.ps1 -Acao start -Perfil distrischool -Conta 455012390303

# Depois de guardar o que for necessário: apaga stack e volumes permanentemente.
./infra/aws/gerenciar.ps1 -Acao delete -Perfil distrischool -Conta 455012390303 -ConfirmarExclusao
```

O Elastic IP do server mantém a origem CloudFront estável após stop/start. A remoção da stack é
assíncrona; acompanhe até `DELETE_COMPLETE`. Os parâmetros privados SSM `/distrischool-demo/app-env`
e `/distrischool-demo/k3s-token` não pertencem ao CloudFormation e devem ser removidos **depois**
da exclusão dos nós, quando não houver necessidade de recuperar as credenciais:

```powershell
aws ssm delete-parameters --profile distrischool --region us-east-2 --names /distrischool-demo/app-env /distrischool-demo/k3s-token
```

## Diagnóstico e apresentação

### EC2 bloqueada por verificação da conta

Na tentativa de 28/11/2026, a criação da instância retornou:

> This account is currently blocked and not recognized as a valid account

O preflight confirmou Free plan, estado `ACTIVE` e saldo de créditos, mas esses resultados não
comprovam que a conta foi liberada para criar EC2. Essa falha bloqueia o provisionamento antes da
instalação do K3s; não indica falha do reconciliador ou da aplicação.

Abra o [atendimento de verificação da conta indicado pelo erro](https://support.console.aws.amazon.com/support/home?region=us-east-1#/case/create?issueType=customer-service&serviceCode=account-management&categoryCode=account-verification)
na conta pessoal usada no deploy, informando a mensagem e a região da tentativa (`us-east-2`).
A liberação depende da AWS. Não altere o Free plan nem faça upgrade para tentar contornar esse bloqueio.

O estado observado após a tentativa foi `ROLLBACK_COMPLETE` na stack `distrischool-demo`, com
todos os recursos listados em `DELETE_COMPLETE` e nenhuma instância EC2. O registro vazio da stack
foi removido e uma consulta posterior confirmou que ela não existe mais.
O parâmetro privado SSM `/distrischool-demo/app-env` foi preservado para uma nova tentativa, mantendo
as mesmas credenciais. Não há URL pública nem smoke AWS concluído nessa tentativa.

Depois da confirmação de liberação pela AWS, confira o estado com `status` e aguarde a remoção do
registro da stack antes de repetir `check` e `provision`. A instalação da aplicação ainda exige uma
release `deploy-<SHA>` efetivamente publicada após os checks do CI; a publicação da branch e do PR
não substitui essa etapa.

### Cluster disponível

`status` mostra plano, stack, eventos e outputs com URL e IDs de instância. Use o Systems Manager
para abrir uma sessão no server e executar:

```sh
sudo kubectl get nodes
sudo kubectl -n distrischool get pods,hpa,pvc
sudo kubectl -n distrischool get events --sort-by=.lastTimestamp
sudo systemctl status distrischool-deploy.timer
sudo journalctl -u distrischool-deploy.service --since '20 minutes ago'
```

Grafana, Prometheus e Mailpit ficam internos. Para apresentar, use port-forward Kubernetes dentro
do server combinado a uma sessão SSM de encaminhamento de porta (plugin Session Manager local).
Por exemplo, no server `sudo kubectl -n distrischool port-forward svc/grafana 3001:3000`; na máquina
local, `aws ssm start-session --profile distrischool --region us-east-2 --target ID_SERVER
--document-name AWS-StartPortForwardingSession --parameters portNumber=3001,localPortNumber=3001`.
Acesse `http://localhost:3001`; a senha é `GRAFANA_ADMIN_PASSWORD` do `.env.aws` privado.

O projeto histórico menciona Terraform/Ansible/EKS; esta demonstração usa CloudFormation/CLI/K3s.
Isso deve ser explicado na apresentação, sem afirmar que são as mesmas ferramentas.

Referências: [K3s](https://docs.k3s.io/release-notes/v1.35.X),
[EBS](https://aws.amazon.com/ebs/pricing/), [IPv4](https://aws.amazon.com/vpc/pricing/),
[CloudFront](https://aws.amazon.com/cloudfront/faqs/).
