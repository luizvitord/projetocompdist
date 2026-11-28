# DistriSchool

Plataforma de gestão escolar com quatro microsserviços (gestão administrativa, gestão escolar, usuários e notificações) e um API Gateway, com mensageria pelo Kafka, monitoramento com Prometheus e Grafana e testes de carga com JMeter.

| Serviço | Porta | Responsabilidade |
|---|---|---|
| `api-gateway` | 8080 | Entrada única; valida o JWT e aplica as permissões por perfil |
| `gestao-administrativa-service` | 8081 | Professores, técnicos, turmas e disciplinas |
| `gestao-escolar-service` | 8082 | Alunos, matrículas, frequência, notas e boletim |
| [`usuarios-service`](usuarios-service/README.md) | 8083 | Login, emissão do JWT e recuperação de senha por e-mail |
| [`notificacao-service`](notificacao-service/README.md) | 8084 | Serviço de Comunicação: notificações a partir dos eventos do Kafka (Spring Cloud Stream), entregues em tempo real por WebSocket |
| `frontend` | 5173 | Portal (React + Vite) |
| Prometheus | 9090 | Coleta das métricas e regras de alerta |
| Grafana | 3001 | Dashboard **DistriSchool — Visão geral** |
| Mailpit | 8025 (web) / 1025 (SMTP) | SMTP de desenvolvimento: guarda os e-mails enviados e os mostra no navegador |

## Executar localmente

Para a pilha completa em containers: `docker compose up --build`. O portal fica em `http://localhost:5173`, o gateway em `http://localhost:8080` e o health check em `/actuator/health`.

Para desenvolvimento do frontend: inicie a infraestrutura e os serviços, depois execute `cd frontend && npm run dev`. O Vite encaminha `/api` para o gateway e o WebSocket `/ws` para o `notificacao-service`.

Login: `coordenacao@distrischool.com` / `123456` (administrador criado pela migration do `usuarios-service`). O login devolve um JWT que o API Gateway exige em todas as rotas `/api`; perfis e permissões estão em [docs/AUTENTICACAO.md](docs/AUTENTICACAO.md).

`scripts/e2e.ps1` testa todas as funcionalidades de ponta a ponta pelo gateway, contra o Compose no ar: autenticação e perfis, cadastros, matrículas, frequência, notas e boletim, notificações (inclusive em tempo real), Kafka, tolerância a falhas e observabilidade. Roda no Windows PowerShell 5.1 e no PowerShell 7, leva uns 5 minutos e gera um relatório JUnit; seções, parâmetros e cobertura em [scripts/README.md](scripts/README.md).

## Roteiro de demonstração dos recursos novos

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

O `scripts/e2e.ps1` confere tudo isso pela API (seções `recuperacao-senha`, `horarios`, `relatorios` e
`notas-avaliacao`).

## Recuperação de senha

Na tela de login, **Esqueci minha senha** leva a `/esqueci-senha`. O usuário informa o e-mail e
recebe um link de uso único, válido por 30 minutos (`/redefinir-senha?token=...`), para criar uma
nova senha; as sessões abertas com a senha antiga caem. A resposta é a mesma para e-mails
cadastrados ou não. O e-mail é enviado pelo `notificacao-service` a partir do evento
`password.reset.requested` do `usuarios-service` (outbox + Kafka).

Para demonstrar: crie uma conta em **Usuários** (ou use uma de teste; trocar a senha da coordenação
quebraria o `scripts/e2e.ps1`), peça a redefinição para o e-mail dela, abra o Mailpit em
`http://localhost:8025`, clique no link do e-mail, defina a nova senha e entre com ela.
Detalhes e o risco aceito do token no Kafka em [usuarios-service/README.md](usuarios-service/README.md).

## Exportação de alunos

Na página **Alunos**, a coordenação (só ADMIN) tem os botões **Exportar CSV** e **Exportar PDF**, que
usam a busca atual da listagem. O CSV abre certo no Excel em português (UTF-8 com BOM, `;`, proteção
contra injeção de fórmula); o PDF tem cabeçalho com data, hora e filtros, número de página e o
cabeçalho da tabela repetido. Só matrícula, nome, data de nascimento, turma e situação da matrícula
(sem dados de contato). API: `GET /api/alunos/exportar?formato=csv|pdf` com os filtros de
`GET /api/alunos`.

## Relatórios

A página **Relatórios** (menu lateral, só ADMIN) tem um cartão por relatório, com filtros,
pré-visualização em tabela e **Exportar CSV** / **Exportar PDF**: visão geral da escola, frequência
por turma, desempenho por turma e disciplina (média, maior e menor, aprovados, em recuperação e
reprovados), ocupação das turmas e carga horária dos professores. O painel inicial da coordenação
mostra os indicadores da visão geral. Cada serviço gera os relatórios dos próprios dados: o
`gestao-escolar-service` (frequência, desempenho, ocupação e visão geral, com os totais de
professores e disciplinas pedidos ao `gestao-administrativa-service`) e o
`gestao-administrativa-service` (carga horária). Endpoints e definições em
[gestao-escolar-service/CLAUDE.md](gestao-escolar-service/CLAUDE.md#relatórios-gerais).

## Notas por avaliação e boletim detalhado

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

## Grade de horários, agenda do professor e calendário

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

## Portal do aluno e do responsável

Usuários `ALUNO` e `RESPONSAVEL` entram pelo mesmo login e vão para `/portal`: dados do aluno ligado à conta, seletor de ano letivo (pelas matrículas dele), boletim, boletim detalhado (a nota de cada avaliação), frequência e a central de notificações. Eles não veem a navegação da coordenação, e as URLs dela redirecionam para o portal. O gateway só deixa esses perfis lerem o aluno cujo id é o `referenciaId` do token; todo o resto responde `403` ([regras](docs/AUTENTICACAO.md#aluno-e-responsavel-só-o-aluno-ligado-à-conta)).

Para entrar no portal, a coordenação cria a conta em **Usuários** e escolhe o perfil `ALUNO` ou `RESPONSAVEL`. Informe no campo de vínculo o id do aluno correspondente (`referenciaId`) e faça login com a nova conta.

Uma conta sem `referenciaId` vê só um aviso para procurar a coordenação.

## Busca nas listagens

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

## Busca de alunos e turmas nos formulários

Os campos que escolhem um aluno, uma turma, uma disciplina ou um professor (matrículas, transferência, avaliações, frequência e ofertas da turma) não carregam mais uma página fixa de opções: são campos de busca (`SearchCombobox`, em `frontend/src/components/ui`) que consultam a API cerca de 300 ms depois da última tecla e mostram até 10 sugestões, por isso funcionam com qualquer quantidade de registros. Aluno: parte do nome, ou o número de matrícula completo se o texto tiver só dígitos. Turma: ano letivo (o atual por padrão; na transferência, o da matrícula) e parte do código ou do nome, pelo filtro `busca` de `GET /api/turmas`. Setas, Enter e Esc funcionam como num `<select>`.

## Notificações em tempo real

O sino no topo do portal mostra as notificações do usuário logado e a contagem de não lidas; uma notificação nova chega por WebSocket (STOMP) e aparece na hora. Para ver: crie um usuário `RESPONSAVEL` ligado a um aluno (pela API, `POST /api/usuarios`), entre com ele numa janela anônima e, na janela da coordenação, lance uma nota para o aluno. O passo a passo, a arquitetura (tópicos, destinatários, idempotência, DLT, fan-out entre réplicas e por que o WebSocket não passa pelo gateway) estão em [docs/NOTIFICACOES.md](docs/NOTIFICACOES.md).

## Monitoramento

O Compose também sobe o Prometheus em `http://localhost:9090` (alvos em `/targets`, alertas em `/alerts`) e o Grafana em `http://localhost:3001` (`admin` / `distrischool`), já com o dashboard **DistriSchool — Visão geral**: throughput, latência p50/p95/p99, erros, réplicas, JVM, HikariCP, circuit breakers, outbox, lag do Kafka e notificações. Nada é configurado à mão: datasource, dashboard e alertas vêm de arquivos. Painéis, alertas e cálculo dos percentis em [docs/MONITORAMENTO.md](docs/MONITORAMENTO.md).

## Testes de carga

`.\load-tests\executar.ps1 -Perfil fumaca -Alvo compose` roda o JMeter pelo Docker (sem instalação) e gera o relatório HTML em `load-tests/resultados/`. Há perfis de fumaça, carga, estresse e HPA, contra o Compose ou o minikube; perfis, roteiro de demonstração e como ler o relatório em [load-tests/README.md](load-tests/README.md), e as execuções registradas em [load-tests/RESULTADOS.md](load-tests/RESULTADOS.md).

## Kubernetes

Use `kubectl apply -k k8s/overlays/minikube`. O Ingress expõe o API Gateway para `/api`, `/administrativa`, `/escolar`, `/usuarios` e `/notificacao`; os serviços de negócio permanecem internos. A única exceção é o WebSocket das notificações (`/ws`), que vai direto para o `notificacao-service` porque o gateway não faz proxy de WebSocket ([detalhes](docs/AUTENTICACAO.md)). O Prometheus e o Grafana também sobem no cluster e são acessados por port-forward (`kubectl port-forward -n distrischool svc/prometheus 9090` e `svc/grafana 3001:3000`). Imagens, recursos, port-forwards e o roteiro de demonstração estão no [k8s/README.md](k8s/README.md).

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
