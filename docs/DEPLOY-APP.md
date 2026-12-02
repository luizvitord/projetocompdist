# Deploy da aplicação em K3s — Azure e AWS

A aplicação roda em dois nós K3s, com a mesma origem HTTPS para portal, `/api` e `/ws`.
Na Azure, Caddy recebe 80/443 no servidor e encaminha HTTP ao IP privado do servidor no NodePort
30880 do Traefik. Na AWS, CloudFront encaminha HTTP ao Traefik na porta 80. O Traefik chega ao
nginx da imagem `frontend`, que já faz os proxies da API e do WebSocket. Veja a criação e operação
em [Azure](AZURE.md) e [AWS](AWS.md).

O reconciliador `infra/aws/deploy.py`, seu bootstrap e `k8s/overlays/aws` são compartilhados.
Os nomes mantêm compatibilidade com releases anteriores; o deploy da aplicação não chama APIs AWS.
O gerenciador Azure `install` prepara server/worker e executa a instalação da release. O comando
`provision` cria somente os recursos ARM. A implantação Azure foi validada no ambiente público
com HTTPS, login e entrega de uma notificação via Kafka, REST e duas conexões WebSocket.
O endereço e as evidências da demonstração estão em [Azure](AZURE.md).

O overlay `k8s/overlays/aws` mantém duas réplicas iniciais dos cinco serviços Java, seus HPAs/PDBs e duas réplicas do frontend. PostgreSQL e Kafka usam `local-path`, presos ao nó com label `distrischool.io/node=server`; o segundo nó usa `distrischool.io/node=worker`. Isso preserva os volumes entre deploys, mas não torna os bancos ou o Kafka altamente disponíveis. A exclusão da infraestrutura pode remover os dados; deploy da aplicação não apaga PVCs nem faz prune.

## Contrato publicado

Cada release `deploy-<SHA de 40 caracteres>` contém `release.json` e `deploy.tar.gz`. O JSON usa `schemaVersion: 1`, `repository`, `commit`, `images` e `bundle` (`url`, `sha256`). As seis imagens são identificadas por `ghcr.io/luizvitord/projetocompdist/<serviço>@sha256:<digest>`. O bundle contém somente YAML/JSON rastreados de `k8s/base` e `k8s/overlays/aws`, sem `.env`, `.secrets`, credenciais ou executáveis.

Somente releases estáveis publicadas pelo fluxo de `master` tornam-se `latest`. Uma release de branch é prerelease e exige seleção explícita. A branch `feat/aws-cicd` não promove código automaticamente para `master`.

O reconciliador valida repositório, tag, os seis digests, URL dos assets e SHA-256 do bundle antes do apply. A extração aceita apenas arquivos YAML/JSON nos dois caminhos permitidos e rejeita links, travessia de diretórios, arquivos ocultos e excesso de tamanho. Não executa scripts da release.

## Instalação inicial

O bootstrap de infraestrutura instala arquivos confiáveis fora do bundle:

- `/opt/distrischool/deploy.py` e `/opt/distrischool/configurar-env.py`, pertencentes a root;
- `/etc/distrischool/app.env`, privado, com as seis variáveis geradas por `scripts/configurar-env.py`;
- `/etc/distrischool/deploy.env`, privado, com a configuração do reconciliador;
- `/etc/distrischool/kubeconfig`, credencial limitada ao namespace `distrischool`;
- as unidades `distrischool-deploy.service` e `distrischool-deploy.timer`.

O conteúdo de `deploy.env` segue este formato, usando a URL pública real do ambiente:

```dotenv
REPOSITORY=luizvitord/projetocompdist
PUBLIC_URL=https://exemplo.eastus2.cloudapp.azure.com
ENV_FILE=/etc/distrischool/app.env
KUBECONFIG=/etc/distrischool/kubeconfig
STATE_DIR=/var/lib/distrischool
```

Na AWS, `PUBLIC_URL` usa o domínio CloudFront; na Azure, usa o FQDN retornado pela Public IP,
com certificado validado pelo Caddy.

O usuário Linux `distrischool` precisa ler esses arquivos privados e escrever somente seu diretório de estado. O instalador deve manter o ownership dos arquivos de estado compatível com esse usuário após o bootstrap. Nunca copie `.env` para GitHub, imagens ou bundle.

O primeiro apply usa temporariamente a credencial administrativa do K3s e `--bootstrap`, pois cria o namespace. Os deploys seguintes usam o kubeconfig limitado e não aplicam objetos Namespace. A instalação das credenciais de automação e do timer é responsabilidade do bootstrap de infraestrutura.

Atualizações do próprio `deploy.py` também exigem uma operação confiável no host. Publicar um PR,
imagem ou bundle não substitui `/opt/distrischool/deploy.py`: o bundle só contém manifests.
Na Azure, `install` instala esses arquivos; a operação existente `admin-access` também envia o
reconciliador atualizado via Managed Run Command e reaplica o commit instalado, ao configurar os
painéis. Veja o procedimento e o estado de ativação em [Azure](AZURE.md).

Exemplo executado no servidor via Azure Managed Run Command ou AWS SSM, com os demais valores do ambiente já carregados pelo instalador:

```sh
KUBECONFIG=/etc/rancher/k3s/k3s.yaml python3 /opt/distrischool/deploy.py \
  --bootstrap --release-tag deploy-0123456789abcdef0123456789abcdef01234567
```

`ENV_FILE` deve existir e ser válido antes de qualquer criação de recurso. O reconciliador reutiliza o helper instalado para preparar os seis arquivos privados do SecretGenerator em um diretório temporário. Os nomes dos Secrets são estáveis. Se um Secret existente divergir do arquivo privado, o deploy falha antes de alterar os recursos; não rotaciona senha de banco ou JWT silenciosamente.

A URL pública substitui `FRONTEND_URL` do serviço de usuários (links de redefinição de senha) e `FRONTEND_ORIGIN` do gateway (CORS). `/ws` continua autenticado pelo JWT no frame STOMP CONNECT. Os Services de Mailpit, Prometheus e Grafana permanecem internos; na demonstração Azure, o Caddy publica `/mailpit/`, `/prometheus/` e `/grafana/` com autenticação administrativa. Túnel/port-forward continua sendo uma alternativa.

## Atualização, consulta e rollback

O timer roda como usuário `distrischool`, consulta a release `latest` e espera cinco minutos após o fim de cada execução antes da próxima. `flock` impede duas implantações simultâneas com o mesmo diretório de estado. A configuração de cinco minutos segue o plano de implementação e substitui o intervalo preliminar de um minuto citado no design.

```sh
sudo systemctl enable --now distrischool-deploy.timer
sudo systemctl start distrischool-deploy.service
sudo systemctl status distrischool-deploy.timer
sudo journalctl -u distrischool-deploy.service --since today
```

Uma release já aplicada é um no-op quando release, URL, configuração dos painéis e manifests renderizados coincidem com o checkpoint, após verificar o bundle e a consistência dos Secrets. Após o apply, o reconciliador espera os rollouts dos bancos, Kafka, serviços Java, frontend, Mailpit, Prometheus e Grafana, com um prazo compartilhado para as esperas. O smoke público confirma HTML, login e handshake WebSocket com STOMP CONNECT autenticado. Não cria alunos, notas ou outros dados de E2E.

O smoke usa o administrador inicial existente. Caso essa credencial seja alterada, defina `SMOKE_EMAIL` e `SMOKE_PASSWORD` no `deploy.env` privado para uma conta válida. Senha e token não aparecem nos logs. Não passe senhas como argumentos de linha de comando.

O estado privado fica em `/var/lib/distrischool` (ou `STATE_DIR`):

| Arquivo | Função |
|---|---|
| `last-good.json` | Checkpoint da última release confirmada: identidade, manifests renderizados, URL e configuração dos painéis. **Contém Secrets**, é gravado atomicamente com modo `0600`; não imprimir, versionar ou publicar. |
| `release.json` | Identidade da última release confirmada, atualizada após rollout e smoke bem-sucedidos. |
| `pending.json` | Tentativa registrada antes do apply, necessária para recuperar uma execução interrompida. |
| `rejected.json` | Commits em quarentena após uma tentativa falha, para impedir repetição automática pelo timer. |
| `status.json` | Resultado, commit tentado e versão ativa quando confirmada; não contém os manifests privados. |
| `last-attempt.json` | Falha anterior ao apply, preservando o status da versão que continua ativa. |

Se apply, rollout ou smoke falhar após o início da tentativa, o reconciliador reaplica o
checkpoint e repete rollout e smoke. Só registra `rolled_back` após essas verificações passarem;
a execução ainda termina com erro para sinalizar que a atualização falhou. Se a recuperação
também falhar, registra `rollback_failed`, mantém a tentativa pendente e impede novas versões
até recuperar. Nesse caso, o último commit bem-sucedido no disco não comprova o estado do cluster.
A saída de erro do kubectl não é reproduzida no journal, pois pode conter patches de Secrets.

Após uma interrupção, a recuperação usa o checkpoint local antes de consultar o GitHub ou
baixar uma nova release. Ainda exige acesso ao Kubernetes e à URL pública para as verificações.
Na primeira implantação não existe versão anterior: uma falha é registrada com rollback
indisponível e pode deixar recursos parcialmente aplicados. Em uma instalação legada com
`release.json`, mas sem checkpoint, o reconciliador reconstrói a release anterior e verifica
rollout e smoke antes de atualizar; se não conseguir, não inicia o apply da candidata.

A quarentena é por commit: uma nova release pode avançar, mas repetir a rejeitada exige as duas
opções explícitas, com o ambiente carregado e a credencial limitada:

```sh
python3 /opt/distrischool/deploy.py \
  --release-tag deploy-0123456789abcdef0123456789abcdef01234567 --retry-failed
```

`--retry-failed` sem `--release-tag` é recusado. O sucesso remove a rejeição desse commit.
A configuração que corresponde exatamente ao checkpoint saudável continua reconhecida como
`unchanged`, mesmo se uma alteração de configuração do mesmo commit tiver falhado.
O comando administrativo `admin-access` também aceita `rolled_back` verificado e pede
retentativa explícita ao reconciliador quando reaplica a configuração dos painéis.
Para escolher manualmente outra release,
use `--release-tag deploy-<SHA anterior>`; pause o timer se quiser mantê-la enquanto `latest`
aponta para uma versão diferente que não está em quarentena.

Antes do apply de uma atualização, o reconciliador recusa mudanças em StatefulSets, PVCs,
Secrets e no inventário de recursos, exceto ConfigMaps. Também protege os ConfigMaps referenciados
pelos StatefulSets. Isso exige uma implantação planejada para alterações de armazenamento,
credenciais ou topologia. Não faz prune: ConfigMaps gerados sem referência podem permanecer.

O rollback restaura imagens e manifests; não desfaz SQL/Flyway, eventos Kafka ou escritas de
dados. Migrations precisam ser compatíveis com a versão anterior. Falhas do cluster, dependências
indisponíveis ou mudanças incompatíveis nos dados podem impedir a recuperação e resultar em
`rollback_failed`; rollback automático não é garantia de disponibilidade total.

## Validação local sem criar recursos de nuvem

```sh
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s infra/aws/tests
python3 scripts/configurar-env.py --output .env.teste --kubernetes-dir k8s/overlays/aws/.secrets
kubectl kustomize k8s/overlays/aws > /tmp/distrischool-render.yaml
```

Use somente credenciais fictícias nessa validação. O YAML renderizado contém Secrets codificados em base64 e não deve ser versionado ou publicado. A renderização direta contém digests e URL placeholder; o reconciliador gera uma kustomization pai com os digests validados e a URL pública antes de aplicar. Os testes locais não substituem a verificação de pull anônimo no GHCR, provisionamento K3s e acesso HTTPS/WebSocket reais.
