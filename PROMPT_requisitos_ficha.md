# Tarefa: completar os requisitos da ficha de avaliação do DistriSchool

Você vai implementar, no DistriSchool, as funcionalidades que ainda faltam na ficha de avaliação
do projeto. Trabalhe em **etapas**, na ordem abaixo, com **um commit por etapa** (padrão do
repositório: `feat: ...`, `fix: ...`, `test: ...`, `docs: ...`). No fim de cada etapa, rode os
testes do que mudou e me mostre um resumo curto antes de seguir para a próxima.

## Etapa 0: preparação

1. Parta da branch `feat/busca-aluno-turma` atualizada (`git pull`) e crie a branch
   `feat/requisitos-ficha`. Não faça merge na `master`.
2. Leia o `CLAUDE.md` da raiz e o de cada serviço, o `README.md` e o `scripts/README.md`. Siga as
   convenções que já existem:
    - DTOs em records e validação com `@Valid`;
    - erros em ProblemDetail pelo `ApiExceptionHandler` de cada serviço;
    - filtros de listagem com Specifications;
    - eventos pelo outbox (`event/` do gestao-escolar-service) e consumo no notificacao-service
      com Spring Cloud Stream;
    - nomes em português;
    - testes de consulta com PostgreSQL real (Testcontainers);
    - testes do frontend com Vitest e Testing Library.
3. **Migrations:** nunca altere uma migration já aplicada. Crie sempre a próxima versão:
    - usuarios-service: V3;
    - gestao-administrativa-service: V7;
    - gestao-escolar-service: V8;
    - notificacao-service: V2.
4. **Contratos:** não quebre os contratos das APIs nem dos eventos que já existem. Campos novos em
   eventos devem ser opcionais. Confirme que os consumidores ignoram campos desconhecidos.
5. **LGPD:** logs trazem só ids, nunca nome, e-mail, telefone, endereço ou token. Exportações só
   têm os campos necessários.
6. Antes de codar, me mostre um plano curto: arquivos, tabelas, endpoints e telas de cada etapa.

---

## Etapa 1: recuperação de senha pelo próprio usuário (e-mail)

### usuarios-service

- **Migration V3:** tabela `token_acesso` com os campos:
    - `id`;
    - `usuario_id` (FK);
    - `tipo` (VARCHAR com CHECK; por enquanto só `REDEFINICAO_SENHA`, mas pronto para
      `VERIFICACAO_EMAIL` no futuro);
    - `token_hash` (CHAR(64), único);
    - `expira_em`, `usado_em` e `created_at`.
- **`POST /api/auth/esqueci-senha` `{ email }`:**
    - Responde sempre **202** com a mesma mensagem ("Se o e-mail estiver cadastrado, você receberá
      um link para redefinir a senha."), exista o e-mail ou não. Não pode permitir descobrir quais
      e-mails estão cadastrados.
    - Para um usuário ativo:
        - gera um token de 32 bytes com `SecureRandom`, em base64url;
        - grava só o SHA-256 dele;
        - usa validade configurável (`seguranca.redefinicao-senha.validade=30m`);
        - invalida os tokens anteriores ainda não usados desse usuário;
        - publica o evento `password.reset.requested`.
- **`POST /api/auth/redefinir-senha` `{ token, senha }`:**
    - A senha segue as mesmas regras do cadastro (6 a 72 caracteres).
    - Token inexistente, vencido ou já usado: **400** com uma mensagem genérica única ("Link
      inválido ou expirado").
    - Token válido, numa só transação: grava o hash BCrypt da senha, marca o token como usado e
      chama `invalidarSessoesExistentes()`. Isso derruba as sessões abertas.
- **Kafka:** o usuarios-service ainda não usa Kafka. Adicione Spring Kafka e o **outbox** no
  mesmo estilo do gestao-escolar-service:
    - tabela de outbox na própria V3;
    - relay e tópico `password.reset.requested`;
    - payload `{ eventId, occurredAt, usuarioId, nome, email, linkRedefinicao, expiraEm }`;
    - link montado com `FRONTEND_URL` (padrão `http://localhost:5173`): `/redefinir-senha?token=...`.
- No README do serviço, documente o risco aceito: o token fica no tópico até expirar. Ele é de
  uso único e vence em 30 min.
- Adicione ao Compose e ao Kubernetes as variáveis do Kafka para o usuarios-service.

### notificacao-service

- Adicione `spring-boot-starter-mail`.
- Crie um consumidor de `password.reset.requested`:
    - idempotente pelo `eventId`, como os outros;
    - com retry e DLT iguais aos demais;
    - que envia um e-mail HTML com versão em texto: assunto "DistriSchool – redefinição de senha",
      o link e o horário de expiração.
- Configuração por variáveis: `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` e `MAIL_REMETENTE`.
- Não registre e-mail nem token em log. Adicione uma métrica de e-mails enviados e de falhas.

### api-gateway

- `POST /api/auth/esqueci-senha` e `POST /api/auth/redefinir-senha` ficam liberados sem token
  (`permitAll`), antes da regra que exige ADMIN.
- Aplique limite de tentativas por IP nos dois, no estilo do `LoginRateLimitFilter` (429 com
  `Retry-After`).

### Infraestrutura

- No `docker-compose.yml`, adicione o serviço **Mailpit** (`axllent/mailpit`), com SMTP na 1025
  e a interface web em `http://localhost:8025`.
- Aponte o notificacao-service para ele.
- No `k8s/`, adicione Deployment e Service do Mailpit e as variáveis em ConfigMap/Secret.

### frontend

- Na tela de login, adicione o link "Esqueci minha senha".
- Rotas públicas:
    - `/esqueci-senha`: formulário de e-mail, que sempre mostra a mesma mensagem de sucesso;
    - `/redefinir-senha?token=...`: nova senha e confirmação. Se der certo, volta ao login com uma
      mensagem de sucesso; se o link for inválido, mostra a mensagem de link inválido ou expirado.
- Adicione testes Vitest dessas telas.

### Testes

- **Unitários:** geração e hash do token, expiração, uso único, invalidação dos anteriores,
  resposta igual para e-mail inexistente.
- **Integração com PostgreSQL real:** repositório e outbox.
- **Notificação:** teste com o test binder.
- **e2e:** crie `scripts/e2e/SecaoRecuperacaoSenha.ps1`:
    1. pede a redefinição;
    2. busca o e-mail na API do Mailpit (`GET http://localhost:8025/api/v1/messages` e a mensagem);
    3. extrai o token e redefine a senha;
    4. faz login com a senha nova;
    5. confere que o token reutilizado dá 400;
    6. confere que o token antigo de sessão dá 401;
    7. restaura a senha original no fim.

---

## Etapa 2: grade de horários, conflitos, horários do professor e calendário

Os dados de turmas, professores e da oferta `TurmaDisciplina` (turma + disciplina + professor)
ficam no **gestao-administrativa-service**. É lá que fica a grade.

### Modelo (V7)

- **`horario_aula`:** `id`, `turma_disciplina_id` (FK), `dia_semana` (SEGUNDA a SABADO),
  `hora_inicio`, `hora_fim`, `sala` (opcional), `created_at` e `updated_at`. Tem
  CHECK `hora_fim > hora_inicio`.
- **`evento_calendario`:** `id`, `titulo`, `descricao` (opcional), `tipo` (FERIADO, RECESSO,
  REUNIAO, EVENTO, INICIO_BIMESTRE, FIM_BIMESTRE), `data_inicio`, `data_fim`, `turma_id`
  (opcional; nulo vale para a escola toda), `created_at` e `updated_at`. Tem
  CHECK `data_fim >= data_inicio`.

### Regras de conflito

Dois horários se sobrepõem quando são no mesmo dia e
`inicioA < fimB && fimA > inicioB`. Encostar (uma aula termina às 08:00 e a outra começa às
08:00) não é conflito. Recuse com **409** e uma mensagem que diga com quem conflita, por
exemplo: "O professor João já tem aula de Matemática na turma 1A na segunda, 07:00–08:00".

1. **Turma:** a mesma turma não pode ter dois horários sobrepostos.
2. **Professor:** o professor da oferta não pode ter horários sobrepostos em turmas diferentes.
   Isso também vale quando se **troca o professor** de uma oferta que já tem horários: confira a
   grade do novo professor antes de aceitar.
3. **Sala** (se informada): a mesma sala não pode ser usada em horários sobrepostos.
4. **Concorrência:** proteja contra dois cadastros simultâneos, por exemplo com
   `SELECT ... FOR UPDATE` no professor e na turma envolvidos, dentro da transação. Escreva um
   teste que prove isso.

### Endpoints

- `GET/POST/PUT/DELETE /api/turmas/{id}/horarios`: grade da turma, com disciplina, professor e
  sala.
- `GET /api/professores/{id}/horarios`: agenda semanal do professor.
- `GET /api/professores/{id}/relatorio?formato=json|csv|pdf`: turmas, disciplinas, aulas por
  semana e **carga horária semanal** (soma das durações).
- `GET/POST/PUT/DELETE /api/calendario/eventos?inicio=AAAA-MM-DD&fim=AAAA-MM-DD&turmaId=`.
- **Eventos Kafka:** ao alterar a grade, publique `schedule.updated` com um campo opcional de
  horários, compatível com os consumidores atuais.

### Autorização no gateway

- A escrita continua só para ADMIN.
- A leitura da grade, da agenda e do calendário vale para ADMIN e PROFESSOR.
- Se for simples, mostre no `/portal` a grade da turma do aluno e o calendário, respeitando a
  allow-list de ALUNO/RESPONSAVEL (`LeituraPorPerfilAuthorizationManager`). Atualize os testes
  dessa allow-list.

### frontend

- **Detalhe da turma:** aba "Grade de horários" com tabela semanal (dias × horários) e
  formulário de inclusão e edição. A mensagem de conflito (409) aparece no formulário.
- **Pessoas → professor:** "Agenda" (grade semanal) e "Relatório" (carga horária, com botões de
  exportação CSV e PDF).
- **Nova página `/calendario`** no menu lateral, com visão mensal em grade (sem biblioteca pesada).
  Ela mostra:
    - os eventos do calendário;
    - as avaliações do período (`GET /api/avaliacoes`, que já tem `data`), com cores por tipo;
    - um filtro por turma.
      O ADMIN cria, edita e remove eventos.
- O layout precisa funcionar em tela de celular.

### Testes

- Unitários das regras de sobreposição: borda encostada, dias diferentes, troca de professor.
- Integração com PostgreSQL real.
- Testes Vitest das telas.
- `scripts/e2e/SecaoHorarios.ps1`:
    - cria horário;
    - tenta um conflito de turma (409);
    - tenta um conflito de professor em outra turma (409);
    - consulta a agenda do professor;
    - cria e lista um evento do calendário.

---

## Etapa 3: exportação de alunos em CSV e PDF

Os alunos ficam no **gestao-escolar-service**.

### Endpoint

`GET /api/alunos/exportar?formato=csv|pdf` aceita **os mesmos filtros da listagem** (busca,
turma etc.) e responde com `Content-Disposition: attachment; filename="alunos-AAAAMMDD.csv|pdf"`.

### Formatos

- **CSV:**
    - UTF-8 com BOM e separador `;`, para abrir certo no Excel em português;
    - aspas e escapes corretos;
    - **proteção contra injeção de fórmula**: prefixar com `'` os valores que começam com `=`, `+`,
      `-`, `@`, tab ou CR.
- **PDF:**
    - biblioteca **OpenPDF** (`com.github.librepdf:openpdf`);
    - cabeçalho com "DistriSchool – Alunos", data e hora de geração e filtros aplicados;
    - tabela com matrícula, nome, data de nascimento, turma e situação da matrícula;
    - número de página e quebra de página com o cabeçalho da tabela repetido.

### Regras

- **Volume:** leia em páginas e escreva por streaming, sem carregar milhares de alunos na
  memória. Meta: até ~5.000 alunos em menos de 2 s.
- **LGPD:**
    - exporte só os campos acima, sem endereço, telefone ou e-mail;
    - exportação só para **ADMIN**: ajuste o gateway com essa regra antes da regra genérica de GET;
    - registre a exportação em log com o id do usuário, o formato, os filtros e a quantidade, sem
      dados pessoais.

### frontend

- Crie `api.download(path, { query, signal })` em `services/http.ts`:
    - reaproveita token, timeout, retry de GET e o tratamento de 401;
    - devolve um Blob e o nome do arquivo (lido do `Content-Disposition`).
- O download é feito com um object URL, já que o token vai no header e um link simples não
  funciona.
- Na página de Alunos, adicione os botões "Exportar CSV" e "Exportar PDF", que usam os filtros
  atuais e mostram um estado de carregamento. Eles só aparecem para ADMIN.

### Testes

- Unitários do gerador CSV (escape, BOM, injeção de fórmula).
- Teste de que o PDF é gerado e tem o número certo de linhas (PDF válido; dá para conferir com o
  próprio OpenPDF).
- Teste de controller (403 para PROFESSOR).
- Vitest dos botões.
- e2e: baixar os dois formatos e conferir o status, o `Content-Type`, o nome do arquivo e o
  cabeçalho do CSV.

---

## Etapa 4: relatórios gerais com exportação

### Regra geral

Cada serviço gera os relatórios dos **próprios dados**: sem consultar o banco de outro serviço. Use
as réplicas locais que já existem (por exemplo, `TurmaReplica` no gestao-escolar-service) ou o
`AdministrativaClient`.

- Todos os endpoints aceitam `formato=json|csv|pdf`.
- Os geradores de CSV e PDF ficam num pacote `relatorio/` de cada serviço que precisar. Não crie
  módulo compartilhado entre serviços: eles devem continuar independentes.
- Faça as agregações em SQL (GROUP BY), não em memória. Crie índices se for preciso.

### Relatórios

1. **Frequência por turma:** o relatório que já existe ganha exportação CSV e PDF.
2. **Desempenho por turma e disciplina:** média, maior e menor nota, aprovados, em recuperação e
   reprovados. Use as regras de `RegrasAprovacao` e do `BoletimService`, sem duplicar a regra.
3. **Ocupação das turmas:** matriculados × capacidade e vagas restantes.
4. **Carga horária dos professores:** vem da Etapa 2, com todos os professores.
5. **Visão geral da escola:**
    - totais de alunos, turmas, professores e disciplinas;
    - matrículas ativas;
    - frequência média;
    - média geral do período.

### frontend

Nova página **`/relatorios`** (só ADMIN, no menu lateral):

- um cartão por relatório, com filtros (ano letivo, turma, disciplina, período, conforme o caso);
- pré-visualização em tabela;
- botões "Exportar CSV" e "Exportar PDF", usando `api.download`.

O Dashboard pode reaproveitar a visão geral.

### Testes

- Integração com PostgreSQL real das consultas de agregação.
- Testes dos geradores.
- Vitest da página.
- `scripts/e2e/SecaoRelatorios.ps1`: cada relatório em JSON, CSV e PDF, com 403 para PROFESSOR
  onde for só ADMIN.

---

## Etapa 5: fechamento

1. Rode e confirme:
    - `sh mvnw -q test` em todos os serviços alterados;
    - `npm run lint`, `npm test -- --run` e `npm run build` no frontend.
2. Rode `docker compose up -d --build` e o `scripts/e2e.ps1` completo (com as seções novas),
   sem falhas.
3. Abra o frontend e teste os fluxos de verdade:
    - recuperar a senha pelo Mailpit;
    - cadastrar horário e ver o conflito;
    - ver o calendário;
    - exportar alunos;
    - abrir os relatórios.
      Se tiver ferramenta de navegador, use; se não tiver, me diga o que eu preciso conferir.
4. Atualize a documentação:
    - README da raiz: funcionalidades, Mailpit na tabela de portas, como demonstrar cada recurso;
    - README de cada serviço: endpoints e eventos novos;
    - `scripts/README.md`;
    - CLAUDE.md, se as convenções mudarem.
5. Inclua os endpoints novos no plano de teste do JMeter (`load-tests/distrischool.jmx`), em
   especial a exportação de alunos e um relatório. Não invente resultados no `RESULTADOS.md`.
6. Me entregue um resumo final:
    - o que foi feito em cada etapa e os commits;
    - como demonstrar cada item;
    - qualquer limitação ou decisão que eu precise conhecer.