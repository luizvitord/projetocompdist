# DistriSchool — proposta de implantação temporária e CI/CD
28/11/2026 • proposta para aprovação, ainda sem provisionamento
Branch de implementação: feat/aws-cicd; master preservada.

## Objetivo
Publicar o sistema da master na internet para uma apresentação acadêmica, preservando serviços Java, frontend, Kafka, PostgreSQL, pods, notificações WebSocket e monitoramento. Automatizar testes e entrega a partir da master. Permanecer no Free plan; nunca ativar Paid ou advanced features como parte da automação.

## Evidência verificada
A AWS CLI 2.42.5 foi instalada apenas na pasta de trabalho deste chat, com assinatura oficial conferida. Um perfil pessoal separado foi autenticado. STS confirmou a conta pessoal esperada; FreeTier respondeu FREE, ACTIVE, USD 100 e validade até 28/05/2027. Região do projeto: us-east-2. Há VPC padrão, nenhuma EC2 e quota de 16 vCPUs. O catálogo lista m7i-flex.large (2 vCPUs, 8 GiB) como elegível. A API Pricing informou USD 0,09576/h por essa instância Linux. A conta usada pelo GitHub CLI tem push no repositório, mas não admin; o conector GitHub tem somente leitura. Nenhum recurso AWS foi criado durante as verificações. A implementação ficará na branch feat/aws-cicd.

## Alternativas consideradas
1. EKS gerenciado: preserva Kubernetes, porém acrescenta custo fixo e não se encaixa no foco de demonstração econômica.
2. EC2 com K3s: recomendado. Mantém Kubernetes e permite executar toda a aplicação em recursos elegíveis, pagos com os créditos da conta.
3. Computador local com túnel público: evita consumo de créditos, mas depende do computador ligado e não constitui execução na AWS.
A conversa fixou AWS e ausência de cobrança. K3s, o tamanho do ambiente e a forma de entrega abaixo são propostas técnicas a aprovar, não decisões já expressas pelo usuário.

## Infraestrutura proposta
Duas EC2 m7i-flex.large em us-east-2, totalizando 4 vCPUs e 16 GiB: um servidor K3s e um worker. Isto preserva as duas réplicas iniciais dos cinco serviços Java. Os requests atuais são aproximadamente 2,92 vCPU e 6,59 GiB, antes de SO, K3s, frontend e ingress. Uma única EC2 elegível de 8 GiB exigiria reduzir réplicas e headroom do HPA. Ajustar requests e limites apenas após medir; não prometer a capacidade de executar simultaneamente todos os HPAs no máximo.

Usar volumes EBS gp3 com tamanho explícito, inicialmente 40 GiB por nó, monitorando espaço durante o ensaio. PostgreSQL e Kafka usam volumes persistentes locais sobre EBS; cada workload stateful fica associado ao nó que guarda seus dados. Reiniciar serviços/EC2 preserva os dados; apagar o ambiente é destrutivo. É um cluster para demonstração, sem alta disponibilidade de bancos, Kafka ou control plane. Teste de tolerância a falhas demonstrará recriação de pods, sem prometer sobrevivência à perda definitiva de nó/volume.

Provisionar com template CloudFormation versionado e AWS CLI, para repetibilidade e remoção rastreável. Usar recursos com prefixo e tags distrischool-demo. A documentação histórica menciona Terraform/Ansible; esta proposta usa CloudFormation/CLI e precisa registrar essa adaptação, sem afirmar que cumpre uma exigência específica dessas ferramentas.

## Acesso público
Frontend, /api e /ws com a mesma origem HTTPS. Proposta: domínio padrão CloudFront (sem compra de domínio), cache desativado para API e WebSocket, encaminhamento de cookies, query strings, Authorization e Upgrade necessários; somente o frontend recebe cache quando seguro. CloudFront encaminha para Traefik na EC2 de entrada; a conexão de origem é HTTP, restrita por security group à lista gerenciada de endereços de origem CloudFront e cabeçalho de origem secreto. O usuário acessa HTTPS; não se promete TLS entre CloudFront e a EC2. Validar suporte e permissões desse desenho no Free plan antes de provisionar. Se inviável, apresentar alternativa HTTPS sem custo sem alterar o plano.

Nunca expor PostgreSQL, Kafka, API Kubernetes, Grafana, Prometheus ou Mailpit diretamente ao público. Administração por Systems Manager; nenhuma chave SSH permanente. Grafana e Mailpit ficam acessíveis por túnel para a demonstração. Email continua simulado no Mailpit, conforme o sistema atual; não incluir envio real sem nova necessidade.

## Configuração da aplicação
Criar overlay AWS com frontend, ingress Traefik, origem pública nas configurações de CORS/reset e imagens imutáveis por digest. Manter minikube e Compose funcionais. Remover da tela de login a dica com as credenciais iniciais do administrador e usar um exemplo genérico no campo de e-mail. Por decisão do usuário, não alterar agora a senha inicial, os segredos locais nem os limites de autenticação, API ou WebSocket. Não editar migrations históricas. O processo de atualização preserva segredos e dados.

## CI/CD ajustado ao Free plan
A política gerenciada da nova conta nega iam:*Provider*, o que impede criar o provedor OIDC GitHub proposto anteriormente. Não migrar de plano para contornar isso.

GitHub Actions executa testes Java, frontend, lint/build, validação de manifests e E2E em Docker Compose isolado. Testcontainers deve encontrar Docker e os relatórios devem comprovar execução. Pull requests não publicam no ambiente. A master, após todos os checks, publica seis imagens públicas no GHCR, associadas ao SHA do commit, e um manifesto de release com os digests. A publicação do manifesto é a última etapa e só ocorre se todas as imagens estiverem disponíveis. O repositório já é público; não incluir credenciais, arquivos locais nem dados de execução nas imagens.

Na EC2, um serviço/timer consulta o manifesto público aprovado a cada minuto e aplica automaticamente novas versões no K3s. Esse é o CD: o merge na master inicia o fluxo e a atualização é automática após os testes. O GitHub não recebe credenciais AWS. A role da EC2 concede somente as permissões AWS que forem necessárias, como SSM. Usar lock para impedir deploy concorrente, verificar origem/release, fixar os digests, esperar rollout e executar smoke de HTTP/login/WebSocket sem testes destrutivos. Registrar SHA aplicado e resultado localmente. Em falha, marcar a release como falha, preservar logs e oferecer rollback explícito da aplicação; não executar rollback automático de banco ou de migrations.

Manifesto de release e rotina de reconciliação devem fazer parte do código versionado. A rotina tem permissões Kubernetes limitadas ao namespace da aplicação. Não executar arbitrariamente scripts recém-baixados como root. Mudanças na infraestrutura e no próprio mecanismo de entrega passam pelo provisionamento via CLI. GITHUB_TOKEN publica os artefatos; configurar pacotes GHCR como públicos e testar pull anônimo antes de depender do deploy. A conta CLI tem push, mas uma alteração que exija admin do proprietário será entregue pronta para ele executar.

## Decisão do usuário sobre segurança — 28/11/2026
O usuário recusou o pacote adicional de proteção contra abuso e consumo de créditos proposto anteriormente. A alteração autorizada nesta etapa é somente remover a divulgação das credenciais iniciais da tela de login, inclusive o exemplo do e-mail administrativo. A senha inicial da conta permanece igual; retirar a dica visual não troca a senha.

Não implementar nesta etapa novos limites gerais de API/WebSocket, lista de IPs, rotação de segredos, verificações adicionais de segredos, NetworkPolicy, bloqueios adicionais de metadados, mudanças de MFA ou monitoramento/parada automática com reserva de USD 50. Os controles existentes permanecem. Os segredos locais são valores de teste versionados (chave JWT e senhas de bancos/Grafana), explicados ao usuário, sem alteração autorizada.

Permanece o objetivo original de usar a conta pessoal no Free plan, sem upgrade para Paid ou advanced features. A proposta de infraestrutura e CI/CD acima continua pendente de aprovação; a remoção da dica de login não representa aprovação de toda a implantação. Nenhum recurso AWS foi criado nesta etapa.

## Custo e encerramento
Somente as duas EC2 custam USD 0,19152 por hora, aproximadamente USD 4,60 por dia ligado. EBS, IPv4 público, CloudFront e tráfego são consumo adicional dos créditos e serão estimados antes da criação; isso não é um total fechado. O limite relevante é permanecer FREE e ACTIVE, com saldo; o script deve recusar criar recursos na conta errada ou no Paid plan. Um comando de parada desliga as EC2 quando não houver ensaio/apresentação. Parar EC2 não elimina custos de volumes/endereço; um comando separado remove todo o ambiente após a apresentação, com confirmação explícita por destruir dados. Não agendar desligamento em horário desconhecido da apresentação.

## Validação e aceitação
- Testes e builds passam no CI, com resultados visíveis no Actions.
- A URL HTTPS abre o frontend, permite login e operações da demonstração.
- Eventos percorrem Kafka e chegam por WebSocket.
- Kubernetes mostra réplicas, probes, métricas e HPA; ensaio de carga respeita a capacidade contratada.
- Um novo commit aprovado na master chega ao ambiente automaticamente; release com testes falhos não chega.
- Reboot/redeploy preserva dados e segredos.
- Procedimentos de parada, retomada, diagnóstico, rollback de aplicação e remoção estão documentados.

## Fora do escopo
Produção duradoura, dados reais de alunos, alta disponibilidade completa, domínio comprado, EKS/RDS/MSK gerenciados, upgrade de conta, reescrita para Vercel e implementação de todos os itens históricos dos PDFs.

## Referências
https://docs.aws.amazon.com/accounts/latest/reference/scps-and-rcps-for-projects.html
https://docs.aws.amazon.com/accounts/latest/reference/supported-services-sign-up-new.html
https://docs.aws.amazon.com/cli/latest/userguide/cli-configure-sign-in.html
https://docs.aws.amazon.com/cli/latest/reference/freetier/get-account-plan-state.html
https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/ec2-free-tier-usage.html

## Referências adicionais de cobrança e segurança
https://docs.aws.amazon.com/accounts/latest/reference/upgrade-account.html
https://docs.aws.amazon.com/accounts/latest/reference/activate-advanced-features.html
https://docs.aws.amazon.com/cost-management/latest/userguide/budgets-managing-costs.html
https://docs.aws.amazon.com/service-authorization/latest/reference/list_freetier.html
