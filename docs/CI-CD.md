# CI/CD com GitHub Actions

O workflow [`.github/workflows/ci-cd.yml`](../.github/workflows/ci-cd.yml) valida o monorepo e publica os artefatos que o reconciliador K3s compartilhado por Azure e AWS instala. Não há credenciais de nuvem no GitHub: o servidor consulta releases públicas. A instalação do cluster e o primeiro deploy são descritos em [Azure](AZURE.md), [AWS](AWS.md) e [Deploy da aplicação](DEPLOY-APP.md).

## Quando executa

| Evento | Testes | Imagens e release | Atualiza o cluster com timer ativo |
|---|---|---|---|
| Pull request para `master` | Sim | Não | Não |
| Push em `feat/aws-cicd` | Sim | Prévia (`prerelease`) | Não; implantação explícita para validar |
| Push/merge em `master` | Sim | Release marcada `latest` | Sim, na próxima consulta do reconciliador |
| Execução manual no Actions | Sim | Não | Não |

A `master` continua recebendo código por merge. Uma falha de teste impede a publicação das imagens; uma falha de imagem impede a release. O manifesto final é liberado somente após todas as seis imagens estarem prontas e acessíveis sem autenticação. Enquanto isso, o cluster mantém a versão anterior.

Depois da publicação, o reconciliador atualizado no host também trata falhas de implantação:
se apply, rollout ou smoke falhar, reaplica a última release confirmada e verifica novamente
rollout e smoke. O commit defeituoso fica em quarentena para o timer não repeti-lo. Essa proteção
complementa os testes do CI e depende da instalação do novo reconciliador no host; um PR ou bundle
não atualiza o executável sozinho. O procedimento e os limites estão em [Deploy da aplicação](DEPLOY-APP.md).

## Validações

- Cinco jobs Maven com Java 21, Docker disponível e relatórios Surefire. O script `scripts/ci/verify_surefire.py` rejeita testes ignorados, relatórios ausentes e suítes Testcontainers que não executaram, inclusive as que herdam a configuração de PostgreSQL de uma classe base.
- Frontend com Node 22: `npm ci`, Vitest, ESLint e build TypeScript/Vite.
- Testes Python de configuração/implantação (`scripts/tests`, `infra/aws/tests` e `infra/azure/tests`), teste PowerShell da sincronização da réplica E2E, validação de Docker Compose e renderização Kustomize dos overlays Minikube e `aws` (compartilhado por Azure/AWS). A preparação exige que o evento Kafka esperado tenha sido aplicado antes de usar a oferta da disciplina, mantendo o prazo de 20 segundos.
- E2E completo no Docker Compose do runner, incluindo Kafka, notificações, WebSocket, recuperação de senha, monitoramento e seções que desligam/religam serviços. Cada execução usa um projeto Compose próprio e credenciais efêmeras. O `finally` do workflow remove os containers e volumes desse ambiente.

O bootstrap do Maven tenta baixar a distribuição até três vezes. Nos builds Docker, `scripts/ci/retry-wrapper-download.sh` permite até três tentativas para a falha conhecida desse download ou HTTP 429 na transferência de artefatos do Maven Central. O segundo caso exige, na mesma linha, `Could not transfer artifact`, a URL oficial `https://repo.maven.apache.org/maven2` e `status code: 429`. HTTP 429 de outros repositórios, erros de compilação e suítes de testes não são repetidos automaticamente.

O login, o envio das imagens e a consulta anônima dos manifests no GHCR usam `scripts/ci/ghcr.sh`: até quatro tentativas, com intervalos de 10, 20 e 40 segundos, somente para EOF, interrupções/timeout de conexão ou HTTP 429/500/502/503/504. O token é reenviado por stdin em cada login, sem entrar nos argumentos. Falhas de autenticação, permissão, certificado ou referência inválida encerram a etapa imediatamente. Se a falha temporária persistir, o job continua reprovado e a release permanece bloqueada; o retry não ignora testes nem publica uma entrega incompleta.

O build Docker do gateway usa Maven `3.9.16` já instalado na imagem oficial, a mesma versão
do Wrapper local. Isso elimina o download adicional da distribuição que falhou nas três
tentativas de uma execução; o estágio de execução da aplicação continua com Java 21 JRE.

Os relatórios Java, frontend e E2E ficam nos **Artifacts** da execução por sete dias, inclusive em caso de falha. Os manifests renderizados e o `.env` não são artefatos, porque contêm valores privados. Os logs do E2E pertencem exclusivamente aos dados sintéticos desse ambiente descartável.

O runner é `ubuntu-24.04`. Docker, Compose, PowerShell e kubectl devem estar disponíveis; a execução falha se uma ferramenta faltar. A versão de PowerShell pré-instalada pode mudar com a imagem do GitHub. As ações usadas estão fixadas por SHA, verificado nos repositórios oficiais em 28/11/2026.

## Artefatos de entrega

Cada imagem recebe a tag do SHA completo do commit, por exemplo:

```text
ghcr.io/luizvitord/projetocompdist/frontend:<commit>
```

O deploy usa `@sha256:...`, não a tag. As seis imagens são: `api-gateway`, `usuarios-service`, `gestao-administrativa-service`, `gestao-escolar-service`, `notificacao-service` e `frontend`.

A release `deploy-<commit>` contém:

- `deploy.tar.gz`: arquivos YAML/JSON rastreados de `k8s/base` e `k8s/overlays/aws`, sem Secrets gerados, `.env`, kubeconfig ou estado local.
- `release.json`: versão do contrato (`schemaVersion: 1`), repositório, commit, seis referências imutáveis e URL/checksum SHA-256 do bundle.

O gerador recusa conjuntos incompletos de imagens, referências de outro repositório, tags mutáveis, duplicações e arquivos privados no bundle. Uma release interrompida permanece como rascunho, sem ser consumida pelo reconciliador; um rerun pode completá-la. Releases já publicadas têm seus assets preservados. Se o mesmo commit da prévia chegar à `master`, a prévia pode ser promovida sem substituir o bundle.

O nome `k8s/overlays/aws` e o reconciliador `infra/aws/deploy.py` são preservados na Azure
por compatibilidade com os bundles publicados. Provisionamento, bootstrap dos hosts e credenciais
de nuvem ficam fora desses assets. Os testes Azure do CI são locais e não criam recursos.
Uma execução verde aprova o código e os artefatos; não comprova provisionamento ou smoke público.

## Primeiro uso do GHCR

O `GITHUB_TOKEN` recebe `packages: write` apenas nos jobs de imagem e `contents: write` apenas na publicação da release. A publicação não exige PAT nem segredo de nuvem. As imagens incluem o rótulo `org.opencontainers.image.source`, que associa o pacote a este repositório.

**As seis imagens precisam permitir acesso anônimo.** O workflow verifica isso antes de publicar a release. Se a verificação falhar por visibilidade privada, o proprietário deve abrir o pacote em **Packages → Package settings → Change visibility → Public** e assegurar que este repositório possui acesso de escrita pelo Actions. Depois de corrigir a configuração, use **Re-run failed jobs**. Se os pacotes já estiverem públicos, nenhuma alteração é necessária. Não inserir credenciais de registro no cluster para contornar essa etapa: a arquitetura usa imagens públicas.

O repositório já é público. A visibilidade dos pacotes é uma configuração separada. Se permissões da organização/conta impedirem a mudança, o administrador precisa ajustá-las.

## Diagnóstico e operação

1. Abra **Actions → CI e entrega Kubernetes → execução** e identifique o primeiro job com falha.
2. Baixe seu artefato de teste. Em falhas E2E, `containers.txt` e `compose.log` mostram o estado do ambiente isolado.
3. Corrija na branch; publique outro commit e aguarde todos os checks.
4. Verifique se a release contém os dois assets e se as seis imagens possuem digest.
5. No cluster Azure ou AWS, confira o SHA aplicado e o resultado de rollout/smoke pelo procedimento de [deploy](DEPLOY-APP.md).

Não execute `scripts/e2e.ps1` contra o ambiente público Azure/AWS: o teste cria dados e interrompe serviços deliberadamente. O pós-deploy usa somente o smoke do reconciliador. O rollback automático só é confirmado como `rolled_back` após rollout e smoke da versão anterior passarem; falha na recuperação permanece como `rollback_failed` e bloqueia novas implantações. A primeira implantação não tem versão anterior para recuperar. SQL, eventos e dados não são revertidos, e migrations precisam preservar compatibilidade com a versão anterior.

Para apresentar o fluxo: **o CI impede publicar uma release que falha nos testes; o deploy tenta
restaurar e verificar a última versão confirmada se a atualização falhar**. Isso não garante
recuperação em qualquer falha do cluster ou dos dados. Essa proteção foi instalada na demonstração
Azure em 02/12/2026, com checkpoint, timer e smoke verificados conforme [Azure](AZURE.md).

Para reproduzir os testes dos helpers sem Docker:

```powershell
python -m unittest discover -s scripts/tests -p test_release.py -v
pwsh -NoProfile -File scripts/tests/test_oferta_replica.ps1
```

## Referências

- [Inventário oficial do runner Ubuntu 24.04](https://github.com/actions/runner-images/blob/main/images/ubuntu/Ubuntu2404-Readme.md)
- [Permissões dos pacotes e acesso anônimo ao GHCR](https://docs.github.com/en/packages/learn-github-packages/about-permissions-for-github-packages)
- [Publicação de imagens no Container registry](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry)
- [Segurança no uso de ações e fixação por commit](https://docs.github.com/en/actions/security-for-github-actions/security-guides/security-hardening-for-github-actions)
