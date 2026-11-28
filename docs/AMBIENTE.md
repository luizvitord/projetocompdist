# Variáveis de ambiente e credenciais locais

As senhas dos quatro PostgreSQL, a senha inicial do Grafana e a chave JWT são fornecidas por
variáveis de ambiente. Os valores não têm fallback no código da aplicação. O `.env` da raiz é
privado, ignorado pelo Git e pelos contextos de build Docker; `.env.example` documenta os nomes,
sem valores. A senha inicial do administrador da **aplicação** continua definida pela migration
existente; somente a dica visual foi removida da tela de login.

## Ambiente novo: Docker Compose

Instale Python 3. Na raiz do repositório, em PowerShell 5.1 ou 7:

```powershell
./scripts/configurar-env.ps1
docker compose config --quiet
docker compose up -d --build
```

No Linux/macOS, o primeiro comando equivalente é `python3 scripts/configurar-env.py`.
O configurador cria `.env` apenas se ele ainda não existe, usando seis valores aleatórios
independentes. Se já existir, valida e preserva os valores; campos vazios/ausentes e JWT com
menos de 32 bytes interrompem o processo. Não copie o `.env.example` vazio antes de gerar;
se preferir preenchê-lo manualmente, forneça todas as seis variáveis.

O formato suportado é `NOME=valor`, uma variável por linha. Comentários começam com `#`, em
linha própria. Aspas externas simples ou duplas são opcionais. Os seis segredos aceitam letras,
números e `_ . / + : = @ % -`, sem espaços ou expansão (`$VAR`, `${VAR}`), para que Compose e
Kubernetes recebam os mesmos bytes. Os valores gerados já usam esse formato. O script não
executa o arquivo e não mostra seus valores. Arquivos novos usam permissão `600` no Linux/macOS;
no Windows, mantenha-os na pasta privada do seu usuário (as ACLs são gerenciadas pelo Windows).

O Compose lê o `.env` da raiz e entrega as variáveis aos containers. Outro arquivo pode ser
selecionado explicitamente: `docker compose --env-file caminho/.env config --quiet`.
Variáveis já exportadas no terminal têm precedência no Compose; não misture valores de outro
ambiente. Evite `docker compose config` sem `--quiet`: a saída completa contém os segredos.

## Bancos e volumes que já existem

**Trocar `POSTGRES_PASSWORD` no ambiente não troca a senha de um banco já inicializado.** A
imagem PostgreSQL utiliza essa variável somente na criação do banco. O configurador não altera
bancos, usuários, volumes nem dados e não tenta descobrir credenciais antigas.

Antes de usar um volume existente, crie/preencha seu `.env` com as senhas que esses bancos já
utilizam. Para torná-las privadas, faça uma rotação coordenada pelo administrador do banco
(`ALTER ROLE ... PASSWORD ...`) e atualize o `.env` correspondente antes de reiniciar as
aplicações. Faça backup e evite registrar as novas senhas no histórico/log de comandos.
Não use `docker compose down -v` como solução para erro de senha: isso apaga os dados.

Alterar `JWT_SECRET` invalida tokens já emitidos e exige novo login. Em instalações do Grafana
com banco persistente, mudar a variável também não troca automaticamente a senha existente;
use o procedimento de reset do próprio Grafana e mantenha o `.env` alinhado.

## Kubernetes / Minikube

Na raiz, usando o mesmo `.env` privado:

```powershell
./scripts/configurar-env.ps1 -KubernetesDir k8s/overlays/minikube/.secrets
kubectl apply -k k8s/overlays/minikube
```

O configurador prepara seis arquivos ignorados em `.secrets/`, lidos pelo `secretGenerator`:

| Arquivo privado | Secret | Campos |
| --- | --- | --- |
| `postgres-administrativa.env` | `postgres-administrativa-credentials` | `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` |
| `postgres-escolar.env` | `postgres-escolar-credentials` | mesmos campos |
| `postgres-usuarios.env` | `postgres-usuarios-credentials` | mesmos campos |
| `postgres-notificacao.env` | `postgres-notificacao-credentials` | mesmos campos |
| `jwt.env` | `jwt-secret` | `JWT_SECRET` |
| `grafana.env` | `grafana-admin` | `GF_SECURITY_ADMIN_USER`, `GF_SECURITY_ADMIN_PASSWORD` |

A execução repetida preserva os arquivos. Se algum divergir do `.env`, o comando falha antes de
escrever os demais. Rotação deve ser coordenada com os bancos; só depois substitua os arquivos
privados apropriados e reaplique. `kubectl kustomize` produz um manifesto que **inclui** valores
em base64: não publique sua saída, não a envie ao GitHub e não a grave nos relatórios do CI.

Para um ambiente AWS novo, use um arquivo separado:

```powershell
./scripts/configurar-env.ps1 -OutputPath .env.aws -KubernetesDir k8s/overlays/aws/.secrets
```

A mesma regra de preservar dados vale para atualizações. `.env.aws` também é ignorado;
não compartilhe credenciais entre ambientes.

## Java executado fora do Compose

Spring recebe variáveis do processo; ele não lê `.env` automaticamente e não precisa de uma
biblioteca dotenv. No terminal/IDE do serviço configure `JWT_SECRET` (gateway, usuários e
notificações) e `DB_PASSWORD` (cada serviço com banco) a partir do `.env` privado. Para um
arquivo gerado pelo configurador, este exemplo PowerShell carrega e seleciona usuários:

```powershell
$localEnv = @{}
Get-Content .env | ForEach-Object {
    if ($_ -match '^([A-Z_]+)=(.+)$') { $localEnv[$matches[1]] = $matches[2] }
}
$env:JWT_SECRET = $localEnv['JWT_SECRET']
$env:DB_PASSWORD = $localEnv['POSTGRES_USUARIOS_PASSWORD']
Set-Location usuarios-service
./mvnw.cmd spring-boot:run
```

Use `POSTGRES_ADMINISTRATIVA_PASSWORD`, `POSTGRES_ESCOLAR_PASSWORD` ou
`POSTGRES_NOTIFICACAO_PASSWORD` para o serviço correspondente. URLs, portas e nomes dos bancos
locais continuam com os padrões existentes. Nenhum segredo de backend deve virar variável
`VITE_*`: essas variáveis são incluídas no JavaScript entregue ao navegador.

## Testes

```powershell
python -m unittest discover -s scripts/tests -p test_configurar_env.py -v
```

As suítes Java usam fixtures de JWT exclusivas de teste e bancos descartáveis do Testcontainers.
Não precisam ler seu `.env`. CI/Compose E2E geram credenciais efêmeras para um ambiente isolado.
Os valores antigos permanecem no histórico do Git; mover para `.env` não os torna privados.
