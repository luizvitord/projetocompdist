# DistriSchool

Plataforma distribuída de gestão escolar: cadastro de alunos, professores, turmas e disciplinas,
matrículas, grade de horários, calendário, chamada, notas, boletim, relatórios e notificações em tempo
real. São quatro microsserviços Spring Boot atrás de um API Gateway. Cada serviço tem o próprio banco
PostgreSQL, e os serviços se comunicam por REST e por eventos no Kafka. O projeto inclui ainda um
portal em React, monitoramento com Prometheus e Grafana, testes de carga com JMeter e implantação no
Docker Compose e no Kubernetes.

## Sumário

- [Arquitetura](#arquitetura)
- [Tecnologias](#tecnologias)
- [Funcionalidades](#funcionalidades)
- [Executar localmente](#executar-localmente)
- [Roteiro de demonstração](#roteiro-de-demonstração)
- [Funcionalidades em detalhe](#funcionalidades-em-detalhe)
- [Resiliência](#resiliência)
- [Monitoramento](#monitoramento)
- [Testes](#testes)
- [Kubernetes](#kubernetes)
- [Estrutura do repositório](#estrutura-do-repositório)
- [Convenções](#convenções)
- [Documentação](#documentação)
- [Equipe](#equipe)

## Arquitetura

```mermaid
flowchart LR
    U([Navegador]) --> FE[frontend<br/>React + nginx :5173]
    FE -->|/api| GW[api-gateway :8080<br/>JWT, perfis, circuit breaker, retry]
    FE -.->|/ws WebSocket| NOT
    GW --> ADM[gestao-administrativa-service :8081]
    GW --> ESC[gestao-escolar-service :8082]
    GW --> USR[usuarios-service :8083]
    GW --> NOT[notificacao-service :8084]
    ESC -->|REST + circuit breaker| ADM
    ADM --- DB1[(PostgreSQL<br/>gestao_administrativa)]
    ESC --- DB2[(PostgreSQL<br/>gestao_escolar)]
    USR --- DB3[(PostgreSQL<br/>usuarios)]
    NOT --- DB4[(PostgreSQL<br/>notificacao)]
    ADM -->|outbox| K{{Kafka}}
    ESC -->|outbox| K
    USR -->|outbox| K
    K --> ESC
    K --> NOT
    NOT -->|SMTP| MP[Mailpit :8025]
```

| Serviço | Porta | Responsabilidade |
|---|---|---|
| `api-gateway` | 8080 | Entrada única. Valida o JWT e a sessão, aplica as permissões por perfil, o circuit breaker, o retry e o limite de tentativas |
| `gestao-administrativa-service` | 8081 | Professores, técnicos, turmas, disciplinas, grade de horários e calendário escolar |
| `gestao-escolar-service` | 8082 | Alunos, matrículas, frequência, avaliações, notas, boletim, exportações e relatórios gerais |
| [`usuarios-service`](usuarios-service/README.md) | 8083 | Contas e perfis, login com emissão do JWT, revogação de sessões e recuperação de senha |
| [`notificacao-service`](notificacao-service/README.md) | 8084 | Serviço de Comunicação: notificações a partir dos eventos do Kafka (Spring Cloud Stream), entregues em tempo real por WebSocket, e o e-mail de redefinição de senha |
| `frontend` | 5173 | Portal web (React + Vite, servido pelo nginx) |
| Prometheus | 9090 | Coleta das métricas e regras de alerta |
| Grafana | 3001 | Dashboard **DistriSchool — Visão geral** |
| Mailpit | 8025 (web) / 1025 (SMTP) | SMTP de desenvolvimento: guarda os e-mails enviados e os mostra no navegador |
| Kafka | 9092 | Broker de eventos (KRaft, um nó) |

**Bancos de dados.** Cada serviço tem o seu PostgreSQL 17, e nenhum serviço lê o banco de outro. O
esquema é versionado com Flyway (`src/main/resources/db/migration` de cada serviço). No Compose, as
portas no host são: administrativa `15432`, escolar `15433`, usuários `15434` e notificação `15435`.

**Eventos no Kafka.** Os eventos são publicados pelo padrão *outbox*: o evento é gravado na mesma
transação do dado e depois enviado ao Kafka. A entrega é "pelo menos uma vez", e os consumidores são
idempotentes.

| Tópico | Produtor | Consumidores |
|---|---|---|
| `student.created` | gestao-escolar | notificacao |
| `enrollment.created` / `enrollment.updated` | gestao-escolar | notificacao |
| `attendance.recorded` | gestao-escolar | notificacao |
| `grade.posted` | gestao-escolar | notificacao |
| `teacher.assigned` | gestao-administrativa | notificacao |
| `staff.created` | gestao-administrativa | notificacao |
| `schedule.updated` | gestao-administrativa | gestao-escolar (réplica local das turmas) e notificacao (nomes de turmas e disciplinas) |
| `password.reset.requested` | usuarios | notificacao (envio do e-mail) |

## Tecnologias

- **Backend:** Java 21 e Spring Boot 4 (Web MVC, Data JPA, Validation, Security/OAuth2 Resource
  Server, Actuator), Spring Cloud Gateway Server MVC, Resilience4j, Spring Kafka e Spring Cloud Stream,
  Flyway, Micrometer/Prometheus e OpenPDF (relatórios em PDF).
- **Frontend:** React 19, TypeScript, Vite 7, Tailwind CSS e Vitest + Testing Library.
- **Infraestrutura:** PostgreSQL 17, Apache Kafka 4.1 (KRaft), Docker Compose, Kubernetes (Kustomize,
  HPA, PDB e Ingress), Prometheus, Grafana, Mailpit e JMeter.
- **Testes:** JUnit 5, Testcontainers (PostgreSQL real), Vitest, `scripts/e2e.ps1` (ponta a ponta pelo
  gateway) e JMeter (carga).

## Funcionalidades

| Módulo | O que tem |
|---|---|
| **Autenticação** | Login com JWT, quatro perfis (Coordenação/ADMIN, Professor, Aluno, Responsável), revogação das sessões ao trocar senha, e-mail ou perfil, recuperação de senha por e-mail e limite de tentativas |
| **Usuários** (só ADMIN) | Cadastro, edição, busca e filtro por perfil, vínculo com aluno ou professor, troca de senha e desativação (sem apagar o histórico) |
| **Alunos** | Cadastro, edição e exclusão, busca, boletim e frequência, e exportação em CSV e PDF |
| **Professores e técnicos** | Cadastro, atribuição a turmas e disciplinas, agenda semanal e relatório de carga horária (CSV e PDF) |
| **Turmas e disciplinas** | Cadastro, ofertas (turma + disciplina + professor), controle de vagas, grade de horários com detecção de conflito de turma, professor e sala, e calendário escolar |
| **Matrículas** | Matrícula, mudança de situação e transferência de turma, com validação de vagas |
| **Frequência** | Chamada por turma e disciplina, relatório de frequência e notificação de falta |
| **Avaliações e notas** | Avaliações com peso e bimestre, lançamento em lote, correção com histórico e motivo, tabela de notas da avaliação e boletim detalhado |
| **Relatórios** (só ADMIN) | Visão geral da escola, frequência, desempenho, ocupação das turmas e carga horária dos professores, em JSON, CSV e PDF |
| **Portal do aluno e do responsável** | Boletim, notas de cada avaliação, frequência, grade de horários, calendário e notificações, só do aluno ligado à conta |
| **Notificações** | Central de notificações com contagem de não lidas e entrega em tempo real por WebSocket |

## Executar localmente

**Pré-requisitos:** Docker Desktop, Git e Python 3 (geração do `.env` privado). O Compose sobe cerca de 15 containers; se o Docker responder
com erro 500 durante o build, aumente a memória disponível para ele. Para desenvolver o frontend fora do
container, também é preciso o Node.js 22. Os scripts de
teste rodam no Windows PowerShell 5.1 ou no PowerShell 7.

```powershell
git clone https://github.com/luizvitord/projetocompdist.git
cd projetocompdist
./scripts/configurar-env.ps1
docker compose up -d --build
docker compose ps        # espere todos ficarem "healthy"
```

- **Portal:** `http://localhost:5173`. Login da coordenação: `coordenacao@distrischool.com` /
  `123456` (administrador criado pela migration do `usuarios-service`).
- **Gateway:** `http://localhost:8080` (health check em `/actuator/health`). Todas as rotas `/api`
  exigem o JWT devolvido pelo login; perfis e permissões em
  [docs/AUTENTICACAO.md](docs/AUTENTICACAO.md).
- **E-mails (Mailpit):** `http://localhost:8025`. Todo e-mail enviado pelo sistema, como o link de
  redefinição de senha, aparece nessa página, inclusive para endereços fictícios. Nenhum e-mail sai
  para a internet. O SMTP do Mailpit fica na porta `1025`, usada pelo `notificacao-service`. Para
  enviar e-mails de verdade, veja [E-mails reais](#e-mails-reais-smtp).
- **Swagger de cada serviço:** `http://localhost:8080/administrativa/swagger-ui.html`, `/escolar/...`,
  `/usuarios/...` e `/notificacao/...`.

**Comandos úteis:**

| Comando | Efeito |
|---|---|
| `docker compose up -d --build` | Reconstrói o que mudou (por exemplo, depois de um `git pull`) e sobe tudo |
| `docker compose up -d --build gestao-escolar-service` | Reconstrói só um serviço |
| `docker compose logs -f api-gateway` | Acompanha o log de um serviço |
| `docker compose down` | Para tudo e **mantém** os dados dos bancos |
| `docker compose down -v` | Para tudo e **apaga** os bancos (volta ao estado inicial) |

**Desenvolvimento do frontend:** com os serviços no ar, rode `cd frontend`, `npm install` e
`npm run dev`. O Vite encaminha `/api` para o gateway e o WebSocket `/ws` para o
`notificacao-service`.

**Windows:** o `.gitattributes` mantém o `mvnw` com fim de linha LF, porque com CRLF o build do
container falha com `./mvnw: not found`. Avisos do Git como "LF will be replaced by CRLF" em outros
arquivos são inofensivos.

## Roteiro de demonstração

Com `docker compose up -d --build` no ar, entre em `http://localhost:5173` como coordenação:

1. **Recuperação de senha**: em **Usuários**, crie uma conta de teste; saia, clique em **Esqueci minha
   senha**, informe o e-mail dela, abra o Mailpit (`http://localhost:8025`), siga o link, defina a nova
   senha e entre com ela. O mesmo link usado de novo mostra "Link inválido ou expirado".
2. **Grade e conflito**: em **Turmas**, abra uma turma com disciplina ofertada, aba **Grade de horários**,
   inclua uma aula; numa segunda turma com o mesmo professor, tente o mesmo horário: o formulário mostra
   o 409 com quem conflita. Em **Professores e Técnicos**, **Agenda e relatório** mostra a agenda e
   exporta a carga horária em CSV e PDF.
3. **Calendário**: no menu **Calendário**, crie um evento (ex.: feriado), veja as avaliações do mês e
   filtre por turma.
4. **Exportação de alunos**: em **Alunos**, busque um nome e use **Exportar CSV** / **Exportar PDF**.
5. **Relatórios**: no menu **Relatórios**, escolha uma turma nos cartões de frequência e desempenho e
   exporte cada relatório; o painel inicial mostra os indicadores da visão geral.
6. **Notas**: em **Avaliações e notas**, use **Lançar notas** numa avaliação, preencha parte dos alunos
   e salve; abra de novo (as notas lançadas aparecem, os outros alunos como "pendente"), altere uma nota,
   informe o motivo e salve; **Histórico** mostra a correção. **Ver notas** mostra a tabela só de leitura
   com média, maior e menor nota e exporta CSV e PDF. No detalhe do aluno (e no portal dele), o
   **Boletim detalhado** mostra cada avaliação com a nota, por disciplina e bimestre.

7. **Notificações**: entre com uma conta de aluno ou responsável numa janela anônima e, na janela da
   coordenação, lance uma nota para o aluno. A notificação aparece no sino na hora.
8. **Resiliência e monitoramento**: abra o Grafana (`http://localhost:3001`), pare um serviço e veja o
   circuit breaker abrir, como descrito em [Resiliência](#resiliência).

O `scripts/e2e.ps1` confere tudo isso pela API (seções `recuperacao-senha`, `horarios`, `relatorios` e
`notas-avaliacao`).

## Funcionalidades em detalhe

### Recuperação de senha

Na tela de login, **Esqueci minha senha** leva a `/esqueci-senha`. O usuário informa o e-mail e
recebe um link de uso único, válido por 30 minutos (`/redefinir-senha?token=...`), para criar uma
nova senha; as sessões abertas com a senha antiga caem. A resposta é a mesma para e-mails
cadastrados ou não. O e-mail é enviado pelo `notificacao-service` a partir do evento
`password.reset.requested` do `usuarios-service` (outbox + Kafka).

Para demonstrar: crie uma conta em **Usuários** (ou use uma de teste; trocar a senha da coordenação
quebraria o `scripts/e2e.ps1`), peça a redefinição para o e-mail dela, abra o Mailpit em
`http://localhost:8025`, clique no link do e-mail, defina a nova senha e entre com ela.
Detalhes e o risco aceito do token no Kafka em [usuarios-service/README.md](usuarios-service/README.md).

#### E-mails reais (SMTP)

No Compose e no minikube, o `notificacao-service` entrega os e-mails ao Mailpit, que os mostra em
`http://localhost:8025` e não envia nada para fora. Para enviar a uma caixa de entrada real (por
exemplo, Gmail com uma [senha de app](https://myaccount.google.com/apppasswords)), crie um
`docker-compose.override.yml` na raiz. Esse arquivo deve ficar fora do Git (`.gitignore`), porque
tem a senha:

```yaml
services:
  notificacao-service:
    environment:
      SPRING_MAIL_HOST: smtp.gmail.com
      SPRING_MAIL_PORT: "587"
      SPRING_MAIL_USERNAME: seuemail@gmail.com
      SPRING_MAIL_PASSWORD: "senha de app"
      SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH: "true"
      SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE: "true"
      MAIL_REMETENTE: "DistriSchool <seuemail@gmail.com>"
```

Depois rode `docker compose up -d notificacao-service`. O link do e-mail aponta para
`http://localhost:5173` e por isso só abre no computador que está rodando o sistema. Para voltar ao
Mailpit, apague o arquivo de override e rode o mesmo comando.

### Exportação de alunos

Na página **Alunos**, a coordenação (só ADMIN) tem os botões **Exportar CSV** e **Exportar PDF**, que
usam a busca atual da listagem. O CSV abre certo no Excel em português (UTF-8 com BOM, `;`, proteção
contra injeção de fórmula); o PDF tem cabeçalho com data, hora e filtros, número de página e o
cabeçalho da tabela repetido. Só matrícula, nome, data de nascimento, turma e situação da matrícula
(sem dados de contato). API: `GET /api/alunos/exportar?formato=csv|pdf` com os filtros de
`GET /api/alunos`.

### Relatórios

A página **Relatórios** (menu lateral, só ADMIN) tem um cartão por relatório, com filtros,
pré-visualização em tabela e **Exportar CSV** / **Exportar PDF**: visão geral da escola, frequência
por turma, desempenho por turma e disciplina (média, maior e menor, aprovados, em recuperação e
reprovados), ocupação das turmas e carga horária dos professores. O painel inicial da coordenação
mostra os indicadores da visão geral. Cada serviço gera os relatórios dos próprios dados: o
`gestao-escolar-service` (frequência, desempenho, ocupação e visão geral, com os totais de
professores e disciplinas pedidos ao `gestao-administrativa-service`) e o
`gestao-administrativa-service` (carga horária). Endpoints e definições em
[gestao-escolar-service/CLAUDE.md](gestao-escolar-service/CLAUDE.md#relatórios-gerais).

### Notas por avaliação e boletim detalhado

- **Lançar notas** (Avaliações e notas): carrega as matrículas da turma e as notas já lançadas da
  avaliação (relacionadas pelo `matriculaId`) e mostra a nota máxima. Para cada aluno, a nota fica
  "lançada" ou "pendente". As notas novas vão juntas no `POST /api/avaliacoes/{id}/notas`; uma nota
  lançada que foi alterada vai no `PUT /api/notas/{id}`, com o motivo, que fica gravado no histórico
  (link **Histórico**).
- **Ver notas** (ADMIN e PROFESSOR): é só leitura. A tabela mostra aluno, matrícula, nota, nota máxima e
  situação, além da média, da maior e da menor nota, com **Exportar CSV** / **Exportar PDF**. API:
  `GET /api/avaliacoes/{id}/notas/relatorio?formato=json|csv|pdf`.
- **Boletim detalhado** (detalhe do aluno e portal): mostra, por disciplina e bimestre, cada avaliação
  (descrição, tipo, data, peso e nota ou "pendente"), a média do bimestre e a média anual. API:
  `GET /api/alunos/{id}/notas?anoLetivo=`. As médias continuam vindo do boletim, que não mudou. No
  portal, o gateway só libera o aluno ligado à conta; para qualquer outro aluno responde 403.

Detalhes em [gestao-escolar-service/CLAUDE.md](gestao-escolar-service/CLAUDE.md#boletim-detalhado).

### Grade de horários, agenda do professor e calendário

- **Grade da turma**: no detalhe da turma, aba **Grade de horários** (dias × horários). A
  coordenação inclui e edita aulas clicando na grade; um conflito de turma, de professor (em outra
  turma do mesmo ano) ou de sala é recusado com a mensagem de quem conflita, no próprio formulário.
- **Professor**: em **Professores e Técnicos**, "Agenda e relatório" abre a agenda semanal e a carga
  horária (aulas por semana e horas), com exportação em CSV e PDF.
- **Calendário** (menu lateral): visão mensal com feriados, recessos, reuniões, eventos e
  início/fim de bimestre, mais as avaliações do mês, com cores por tipo e filtro por turma. A
  coordenação cria, edita e remove eventos.
- **Portal**: o aluno e o responsável veem a grade e o calendário da turma do aluno.

Para demonstrar: crie duas turmas com a mesma disciplina e o mesmo professor, inclua uma aula na
segunda às 07:00 numa delas e tente a mesma hora na outra (409). Regras e endpoints em
[gestao-administrativa-service/CLAUDE.md](gestao-administrativa-service/CLAUDE.md#grade-de-horários-e-conflitos).

### Portal do aluno e do responsável

Usuários `ALUNO` e `RESPONSAVEL` entram pelo mesmo login e vão para `/portal`: dados do aluno ligado à conta, seletor de ano letivo (pelas matrículas dele), boletim, boletim detalhado (a nota de cada avaliação), frequência e a central de notificações. Eles não veem a navegação da coordenação, e as URLs dela redirecionam para o portal. O gateway só deixa esses perfis lerem o aluno cujo id é o `referenciaId` do token; todo o resto responde `403` ([regras](docs/AUTENTICACAO.md#aluno-e-responsavel-só-o-aluno-ligado-à-conta)).

Para entrar no portal, a coordenação cria a conta em **Usuários** e escolhe o perfil `ALUNO` ou `RESPONSAVEL`. Informe no campo de vínculo o id do aluno correspondente (`referenciaId`) e faça login com a nova conta.

Uma conta sem `referenciaId` vê só um aviso para procurar a coordenação.

### Busca nas listagens

Alunos, Disciplinas, Pessoas (professores e técnicos), Turmas, Matrículas e Avaliações têm um campo de busca
(`SearchInput`, em `frontend/src/components/ui`) que consulta a API cerca de 300 ms depois da última tecla,
cancela a consulta anterior e volta para a página 1. A busca e a página ficam na URL
(`?busca=...&pagina=...`), então recarregar a tela ou voltar no navegador mantém o filtro; × ou Esc limpam.
A busca é feita no servidor, junto com a paginação e os outros filtros, pelo parâmetro `busca` das
listagens (até 100 caracteres; sem diferenciar maiúsculas nem acentos, pela extensão `unaccent` do
PostgreSQL):

| Endpoint | Campos pesquisados |
|---|---|
| `GET /api/alunos` | nome, número de matrícula, email |
| `GET /api/professores` | nome, email, qualificação |
| `GET /api/tecnicos` | nome, email, setor (nunca o CPF) |
| `GET /api/disciplinas` | código, nome |
| `GET /api/turmas` | código, nome |
| `GET /api/matriculas` | nome e número de matrícula do aluno, código e nome da turma |
| `GET /api/avaliacoes` | descrição, código e nome da turma, nome da disciplina |

Avaliações e Matrículas aparecem das mais recentes para as mais antigas (`sort=data,desc&sort=id,desc` e
`sort=id,desc`, enviados pelo frontend), com o total de registros. Avaliações também filtram por turma,
disciplina e bimestre, e a avaliação recém-salva aparece no topo da página 1.

### Busca de alunos e turmas nos formulários

Os campos que escolhem um aluno, uma turma, uma disciplina ou um professor (matrículas, transferência, avaliações, frequência e ofertas da turma) são campos de busca (`SearchCombobox`, em `frontend/src/components/ui`) que consultam a API cerca de 300 ms depois da última tecla e mostram até 10 sugestões, por isso funcionam com qualquer quantidade de registros. Aluno: parte do nome, ou o número de matrícula completo se o texto tiver só dígitos. Turma: ano letivo (o atual por padrão; na transferência, o da matrícula) e parte do código ou do nome, pelo filtro `busca` de `GET /api/turmas`. Setas, Enter e Esc funcionam como num `<select>`.

### Notificações em tempo real

O sino no topo do portal mostra as notificações do usuário logado e a contagem de não lidas; uma notificação nova chega por WebSocket (STOMP) e aparece na hora. Para ver: crie um usuário `RESPONSAVEL` ligado a um aluno (pela API, `POST /api/usuarios`), entre com ele numa janela anônima e, na janela da coordenação, lance uma nota para o aluno. O passo a passo, a arquitetura (tópicos, destinatários, idempotência, DLT, fan-out entre réplicas e por que o WebSocket não passa pelo gateway) estão em [docs/NOTIFICACOES.md](docs/NOTIFICACOES.md).

## Resiliência

Se um serviço cair, os outros continuam funcionando. Só as telas que dependem do serviço parado
mostram "Serviço temporariamente indisponível".

| Mecanismo | Onde | Como funciona |
|---|---|---|
| **Circuit breaker** | `api-gateway`, um por rota (Resilience4j) | Abre quando 50% das últimas 20 chamadas falham (mínimo de 10). Fica 30 s respondendo 503 na hora, sem esperar o serviço, e depois testa com 3 chamadas antes de fechar |
| **Retry** | `api-gateway` | Só em GET: 2 novas tentativas (200 ms e 400 ms) em erro de conexão ou 502/503/504. Escritas nunca são repetidas |
| **Retry + circuit breaker** | `gestao-escolar-service` → `gestao-administrativa-service` | Até 3 tentativas (300 ms) e circuit breaker próprio na consulta de turmas |
| **Réplica local** | `gestao-escolar-service` | Guarda uma cópia das turmas e ofertas recebida pelo `schedule.updated`. Com a réplica, matrícula, chamada e avaliação não dependem do serviço administrativo estar no ar |
| **Retry no navegador** | `frontend/src/services/http.ts` | GET com 2 novas tentativas, espera exponencial com variação aleatória e respeito ao `Retry-After` |
| **Outbox** | Serviços que publicam eventos | Se o Kafka estiver fora, os eventos ficam no banco e são enviados quando ele voltar |
| **DLT** | Consumidores do Kafka | 3 tentativas por mensagem; depois disso, a mensagem vai para o tópico `<tópico>.DLT` sem travar a fila |
| **Limite de tentativas** | `api-gateway` | Login: 10 por minuto por IP. Recuperação e redefinição de senha: 10 a cada 15 min por IP (429 com `Retry-After`) |
| **Reinício automático** | Docker Compose e Kubernetes | `restart: unless-stopped` no Compose; health checks (`liveness`/`readiness`), HPA e PDB no Kubernetes |

Para ver o circuit breaker: com o sistema no ar, rode `docker compose stop gestao-escolar-service` e
abra **Alunos** algumas vezes. As primeiras requisições falham depois das novas tentativas do retry.
Após 10 falhas, o circuito abre e o gateway passa a responder 503 na hora, sem chamar o serviço. O
Grafana mostra o estado no painel de circuit breakers.
`docker compose start gestao-escolar-service` religa o serviço, e o circuito fecha sozinho.

## Monitoramento

O Compose também sobe o Prometheus em `http://localhost:9090` (alvos em `/targets`, alertas em `/alerts`) e o Grafana em `http://localhost:3001` (usuário `admin`, senha `GRAFANA_ADMIN_PASSWORD` do `.env`), já com o dashboard **DistriSchool — Visão geral**: throughput, latência p50/p95/p99, erros, réplicas, JVM, HikariCP, circuit breakers, outbox, lag do Kafka e notificações. Nada é configurado à mão: datasource, dashboard e alertas vêm de arquivos. Painéis, alertas e cálculo dos percentis em [docs/MONITORAMENTO.md](docs/MONITORAMENTO.md).

## Testes

| Tipo | Como rodar | O que cobre |
|---|---|---|
| **Unitários e de integração** (backend) | Em cada serviço: `.\mvnw.cmd test` (Windows) ou `sh mvnw test` | Regras de negócio, controllers e consultas com PostgreSQL real (Testcontainers, que exige o Docker no ar) |
| **Frontend** | Em `frontend`: `npm test -- --run`, `npm run lint` e `npm run build` | Telas e componentes (Vitest + Testing Library), lint e checagem de tipos |
| **Ponta a ponta** | `.\scripts\e2e.ps1`, com o Compose no ar | Tudo pelo gateway: autenticação e perfis, cadastros, matrículas, frequência, notas e boletim, grade e conflitos, recuperação de senha (pelo Mailpit), relatórios, notificações (inclusive em tempo real), Kafka, tolerância a falhas e observabilidade |
| **Carga** | `.\load-tests\executar.ps1 -Perfil fumaca -Alvo compose` | Throughput e latência sob carga (JMeter pelo Docker, sem instalação) |

O `e2e.ps1` roda no Windows PowerShell 5.1 e no PowerShell 7, leva alguns minutos e gera um relatório
JUnit. Seções, parâmetros e cobertura estão em [scripts/README.md](scripts/README.md).

Os testes de carga têm os perfis fumaça, carga, estresse e HPA, contra o Compose ou o minikube, e geram
o relatório HTML em `load-tests/resultados/`. Perfis, roteiro de demonstração e como ler o relatório
estão em [load-tests/README.md](load-tests/README.md). As execuções registradas ficam em
[load-tests/RESULTADOS.md](load-tests/RESULTADOS.md).

## Kubernetes

Prepare os Secrets com `./scripts/configurar-env.ps1 -KubernetesDir k8s/overlays/minikube/.secrets` e use `kubectl apply -k k8s/overlays/minikube`. O Ingress expõe o API Gateway para `/api`, `/administrativa`, `/escolar`, `/usuarios` e `/notificacao`; os serviços de negócio permanecem internos. A única exceção é o WebSocket das notificações (`/ws`), que vai direto para o `notificacao-service` porque o gateway não faz proxy de WebSocket ([detalhes](docs/AUTENTICACAO.md)). O Prometheus e o Grafana também sobem no cluster e são acessados por port-forward (`kubectl port-forward -n distrischool svc/prometheus 9090` e `svc/grafana 3001:3000`). Imagens, recursos, port-forwards e o roteiro de demonstração estão no [k8s/README.md](k8s/README.md).

## Estrutura do repositório

```text
api-gateway/                    Gateway (rotas, segurança, resiliência)
gestao-administrativa-service/  Professores, técnicos, turmas, disciplinas, horários, calendário
gestao-escolar-service/         Alunos, matrículas, frequência, avaliações, notas, relatórios
usuarios-service/               Contas, login (JWT), sessões, recuperação de senha
notificacao-service/            Notificações (Kafka + WebSocket) e e-mail
frontend/                       Portal React + Vite (src/features: uma pasta por tela)
monitoring/                     Prometheus (alvos e alertas) e Grafana (datasource e dashboard)
load-tests/                     Plano JMeter, script de execução e resultados
k8s/                            Manifestos Kustomize (base + overlay do minikube)
scripts/                        Teste de ponta a ponta (e2e.ps1 e suas seções)
docs/                           Documentação de autenticação, notificações, monitoramento etc.
docker-compose.yml              Pilha completa para desenvolvimento
```

Cada serviço Java segue a mesma organização: um pacote por assunto (`aluno`, `matricula`, `turma`...),
com controller, service, repository, entidade e DTOs em records, mais `common/` (tratamento de erros em
ProblemDetail) e `event/` (outbox e Kafka).

## Convenções

- **Commits** no padrão Conventional Commits, em português: `feat: ...`, `fix: ...`, `test: ...`,
  `docs: ...`, `chore: ...`.
- **Migrations** do Flyway nunca são alteradas depois de aplicadas: toda mudança de esquema é uma nova
  versão.
- **Eventos** só ganham campos opcionais, para não quebrar consumidores.
- **LGPD:** logs trazem só ids, nunca nome, e-mail, telefone, endereço, CPF ou token. As exportações
  têm só os campos necessários.
- Detalhes para quem for alterar o código estão no [CLAUDE.md](CLAUDE.md) da raiz e no de cada serviço.

## Documentação

| Documento | Assunto |
|---|---|
| [docs/EXECUTAR-FRONTEND-API-GATEWAY.md](docs/EXECUTAR-FRONTEND-API-GATEWAY.md) | Executar o portal e o API Gateway |
| [docs/AUTENTICACAO.md](docs/AUTENTICACAO.md) | Login, JWT, perfis, permissões e recuperação de senha |
| [docs/NOTIFICACOES.md](docs/NOTIFICACOES.md) | Arquitetura das notificações |
| [docs/MONITORAMENTO.md](docs/MONITORAMENTO.md) | Métricas, dashboard e alertas |
| [load-tests/README.md](load-tests/README.md) | Testes de carga com JMeter |
| [scripts/README.md](scripts/README.md) | Teste de ponta a ponta (`e2e.ps1`): seções, parâmetros e cobertura |
| [docs/E2E-PROBLEMAS.md](docs/E2E-PROBLEMAS.md) | Divergências entre o documentado e o real encontradas pelo e2e |
| [k8s/README.md](k8s/README.md) | Implantação no Kubernetes (minikube) |
| [usuarios-service/README.md](usuarios-service/README.md) | Endpoints, recuperação de senha e o evento `password.reset.requested` |
| [notificacao-service/README.md](notificacao-service/README.md) | Detalhes do `notificacao-service` (notificações e e-mail) |

## Equipe

- Luiz Vitor Dantas Freitas ([@luizvitord](https://github.com/luizvitord))
- Janylson Filho ([@JanylsonFilho](https://github.com/JanylsonFilho))
- [@gbrlevi](https://github.com/gbrlevi)

## Azure, AWS e CI/CD

A implantação de demonstração foi preparada para duas VMs Azure com K3s e HTTPS via Caddy.
A alternativa AWS usa EC2/K3s e CloudFront; seu provisionamento ficou bloqueado pela verificação
da conta. O ambiente Azure foi publicado e validado; o procedimento e as evidências estão
em [docs/AZURE.md](docs/AZURE.md).

Grafana, Prometheus e Mailpit podem ser acessados por `/grafana/`, `/prometheus/` e `/mailpit/`
no mesmo domínio HTTPS, após habilitar `admin-access`. Os três exigem a senha administrativa;
veja [acesso aos painéis](docs/AZURE.md#abrir-grafana-prometheus-e-mailpit-pelo-domínio).

GitHub Actions testa os cinco serviços Java, frontend, infraestrutura, manifests e E2E isolado
antes de publicar seis imagens e uma release. Com o timer habilitado, o cluster consulta releases
estáveis publicadas após merge na master. A branch `feat/aws-cicd` publica apenas prévias,
instaladas explicitamente; este fluxo não faz merge.

- [Variáveis de ambiente e dados existentes](docs/AMBIENTE.md)
- [Criar a conta gratuita e operar a Azure](docs/AZURE.md)
- [Provisionar, parar e remover a AWS](docs/AWS.md)
- [Pipeline e primeira publicação dos pacotes GHCR](docs/CI-CD.md)
- [Reconciliação, diagnóstico e rollback](docs/DEPLOY-APP.md)
