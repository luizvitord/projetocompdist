# Autenticação e perfis de acesso

O requisito do projeto pede um "Serviço de Usuários com JWT: autenticação, autorização e perfis
(aluno, professor, admin, pai)". A implementação escolhe sempre a opção mais simples de entender.

## Visão geral

```
Navegador ──login──> API Gateway ──> usuarios-service ──> confere a senha (BCrypt) e devolve um JWT
    │
    └──demais requisições com "Authorization: Bearer <token>"──> API Gateway
                                                                   │ valida assinatura e expiração
                                                                   │ confere o perfil da rota
                                                                   └──> gestao-escolar / gestao-administrativa
```

- **usuarios-service** (porta 8083, banco `usuarios`): guarda os usuários e emite o token no login.
- **api-gateway**: valida o token de toda requisição HTTP. Sem token válido, responde `401`. Com
  token válido mas perfil sem permissão, responde `403`. É o único ponto que valida o token,
  **exceto no WebSocket de notificações** (abaixo).
- **Serviços de negócio**: não mudaram. Confiam no gateway, que é a entrada externa das APIs (Ingress).
- **notificacao-service**: também valida o token (mesmo segredo), por dois motivos. Na API REST,
  ele precisa saber de quem são as notificações, e tira o destinatário das claims `perfil` e
  `referenciaId` do próprio token, nunca de parâmetros. No WebSocket, ele é a porta de entrada.

## Exceção: WebSocket de notificações

O gateway é o Spring Cloud Gateway **Server MVC**, que não faz proxy de WebSocket (a versão em uso,
5.0.4, não tem suporte). Por isso o endpoint `/ws` vai **direto** para o `notificacao-service`:

```
Navegador ──/api/...──> nginx do frontend / Ingress ──> API Gateway (valida o JWT) ──> serviços
    │
    └──/ws (WebSocket)──> nginx do frontend / Ingress "distrischool-ws" ──> notificacao-service
                                                                              valida o JWT no frame CONNECT
```

| Ambiente | Quem encaminha o `/ws` |
|---|---|
| Docker Compose | `frontend/nginx.conf` (`location = /ws`) |
| Frontend em modo de desenvolvimento | proxy do Vite (`/ws` → `http://localhost:8084`) |
| Kubernetes | Ingress `distrischool-ws` |

O navegador não consegue enviar cabeçalhos no handshake do WebSocket, então o token vai no frame
`CONNECT` do STOMP (`Authorization: Bearer <token>`). Sem token válido, o `notificacao-service`
recusa a conexão. Depois de conectado, o cliente só consegue assinar a própria fila
(`/user/queue/notificacoes`). Detalhes no
[README do notificacao-service](../notificacao-service/README.md).

## Decisões

| Decisão | Escolha | Por quê |
|---|---|---|
| Assinatura do token | HS256 com um segredo compartilhado (`JWT_SECRET`) | Uma única chave, configurada no usuarios-service e no gateway |
| Quem valida o token | O api-gateway (e o notificacao-service, para as notificações) | Os serviços de negócio continuam simples; o Ingress só expõe o gateway e o `/ws` |
| Renovação | Sem refresh token; o token vale 8 horas (`JWT_VALIDADE`) | Ao expirar, o frontend volta para o login |
| Senhas | Hash BCrypt | A senha em texto puro nunca é gravada |

## Perfis e permissões

| Rota | ADMIN | PROFESSOR | ALUNO | RESPONSAVEL |
|---|:-:|:-:|:-:|:-:|
| `POST /api/auth/login` | livre | livre | livre | livre |
| `POST /api/auth/esqueci-senha` e `POST /api/auth/redefinir-senha` | livre | livre | livre | livre |
| Consultas (`GET /api/...`), exceto `/api/usuarios` | ✔ | ✔ | só as da tabela abaixo | só as da tabela abaixo |
| Lançar notas e frequência (`/api/avaliacoes`, `/api/notas`, `/api/frequencias`) | ✔ | ✔ | | |
| Demais alterações (alunos, turmas, matrículas, professores...) | ✔ | | | |
| Administração de usuários (`/api/usuarios`) | ✔ | | | |
| Exportação de alunos (`GET /api/alunos/exportar`) | ✔ | | | |
| Relatórios gerais (`/api/relatorios/**`) | ✔ | | | |
| Relatório de frequência por turma (`GET /api/frequencias/relatorio`, com exportação) | ✔ | ✔ | | |
| Notas de uma avaliação (`GET /api/avaliacoes/{id}/notas/relatorio`, com exportação) | ✔ | ✔ | | |
| Notificações do próprio usuário (`/api/notificacoes/**`, todos os métodos) | ✔ | ✔ | ✔ | ✔ |
| Grade de horários e calendário: consulta | ✔ | ✔ | grade de qualquer turma e calendário | grade de qualquer turma e calendário |
| Grade de horários e calendário: alteração (`POST`/`PUT`/`DELETE`) | ✔ | | | |

As regras ficam em [`SecurityConfig`](../api-gateway/src/main/java/com/distrischool/api_gateway/config/SecurityConfig.java).

### ALUNO e RESPONSAVEL: só o aluno ligado à conta

O campo `referenciaId` do usuário liga a conta ao professor (PROFESSOR) ou ao aluno (ALUNO e
RESPONSAVEL) nos outros serviços, e vai no token. Para ALUNO e RESPONSAVEL, o gateway usa uma
**lista de permissões** (allow-list): tudo o que não está nela responde `403`, inclusive GET.

| Requisição | Condição |
|---|---|
| `GET /api/alunos/{id}` | `{id}` == `referenciaId` |
| `GET /api/alunos/{id}/boletim` | `{id}` == `referenciaId` |
| `GET /api/alunos/{id}/notas` (boletim detalhado) | `{id}` == `referenciaId` |
| `GET /api/frequencias/alunos/{id}` | `{id}` == `referenciaId` |
| `GET /api/matriculas` | parâmetro `alunoId` presente uma única vez e igual a `referenciaId`; além dele, só `anoLetivo`, `status` e a paginação (`page`, `size`, `sort`) |
| `GET /api/turmas/{id}/horarios` | qualquer turma, sem parâmetros (a grade não tem dado pessoal; o portal mostra a da turma do aluno) |
| `GET /api/calendario/eventos` | só os parâmetros `inicio`, `fim` e `turmaId` |
| `/api/notificacoes/**` | qualquer método; o `notificacao-service` filtra pelo dono do token |
| `POST /api/auth/login`, `/api/auth/esqueci-senha`, `/api/auth/redefinir-senha` | livre |

- **Token sem `referenciaId`** (ou com um valor que não é número): só notificações e login. O
  usuarios-service já não cria contas assim (PROFESSOR, ALUNO e RESPONSAVEL exigem um vínculo
  positivo e ADMIN não pode ter vínculo; os dois casos respondem `409`), mas a regra continua no
  gateway como defesa.
- **Como o id é comparado**
  ([`LeituraPorPerfilAuthorizationManager`](../api-gateway/src/main/java/com/distrischool/api_gateway/config/LeituraPorPerfilAuthorizationManager.java)):
  o caminho, como chegou e sem decodificar, precisa casar **inteiro** com a rota, e o id precisa ser
  um inteiro positivo sem zeros à esquerda, igual ao `referenciaId`. Por isso `/api/alunos/12abc`,
  `/api/alunos/012`, `/api/alunos/%31%32` e `/api/alunos/12/` (barra final) não passam. Antes disso,
  o firewall do Spring Security recusa caminhos com `..`, `//`, `;`, `%2F` ou `%2E` (de qualquer
  perfil), então `/api/alunos/12/../13` nunca chega a ser lido como outro aluno.
- **Matrículas**: `alunoId=12&alunoId=13` (parâmetro repetido) e a listagem sem `alunoId` são
  recusadas. Os outros filtros aceitos só restringem o resultado (o serviço combina os filtros com
  E), então não ampliam a consulta para outros alunos. Um `turmaId` junto é recusado.
- ADMIN e PROFESSOR continuam consultando tudo. Restringir o PROFESSOR às próprias turmas é um
  próximo passo.

O portal (`/portal` no frontend) usa só essas rotas; veja o [README](../README.md#portal-do-aluno-e-do-responsável).

### Formato do 403

Todo `403` do gateway sai como ProblemDetail (`application/problem+json`), como os `503` e `429`.
O de perfil sem permissão mantém o `WWW-Authenticate: Bearer error="insufficient_scope", ...` do
resource server:

```json
{"type": "about:blank", "title": "Acesso negado", "status": 403,
 "detail": "O seu perfil não tem permissão para acessar este recurso.", "instance": "/api/alunos/13"}
```

Um caminho recusado pelo firewall também responde `403`, com o `detail` "O caminho da requisição
não é permitido." (antes, virava um `401` vindo do `/error`, ou um `400` do Tomcat no caso do
`%2F`). Sem token válido, a resposta continua `401` sem corpo, com
`WWW-Authenticate: Bearer`.

## Recuperação de senha pelo próprio usuário

Além do login, só duas rotas são livres no gateway: `POST /api/auth/esqueci-senha` (pede o link
por e-mail) e `POST /api/auth/redefinir-senha` (troca a senha com o token do link). O portal tem
o link "Esqueci minha senha" na tela de login e as páginas públicas `/esqueci-senha` e
`/redefinir-senha?token=...`; elas nunca enviam o token de sessão guardado no navegador.

- **Limite por IP**, cada rota com o próprio balde, no estilo do login: 10 pedidos a cada 15
  minutos (`gateway.resiliencia.esqueci-senha.*` e `gateway.resiliencia.redefinir-senha.*`).
  Excedido, `429` com ProblemDetail e `Retry-After`, sem chegar ao usuarios-service.
- **Não revela quem está cadastrado**: o pedido responde sempre `202` com a mesma mensagem.
- **Token de uso único**, 30 minutos de validade, só o SHA-256 no banco; um pedido novo invalida
  os anteriores. Token que não serve: `400` "Link inválido ou expirado".
- **Sessões abertas caem**: a redefinição incrementa a versão da sessão do usuário, e o gateway
  recusa com `401` os JWT emitidos antes (como na troca de senha pela coordenação).

Fluxo completo, evento `password.reset.requested` e o risco aceito do token no Kafka em
[usuarios-service/README.md](../usuarios-service/README.md); o envio do e-mail em
[notificacao-service/README.md](../notificacao-service/README.md#e-mail-de-redefinição-de-senha).

## Conteúdo do token

```json
{
  "iss": "distrischool-usuarios",
  "sub": "1",
  "nome": "Coordenação",
  "email": "coordenacao@distrischool.com",
  "perfil": "ADMIN",
  "referenciaId": 3,
  "iat": 1767268800,
  "exp": 1767297600
}
```

## Usando a API

A migration cria o administrador inicial `coordenacao@distrischool.com` / `123456`.

```bash
# 1. Login
curl -s -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email": "coordenacao@distrischool.com", "senha": "123456"}'
# {"token": "eyJ...", "expiraEm": "...", "usuario": {"id": 1, "perfil": "ADMIN", ...}}

# 2. Demais chamadas levam o token
TOKEN=eyJ...
curl http://localhost:8080/api/alunos -H "Authorization: Bearer $TOKEN"

# 3. Cadastrar um professor (somente ADMIN)
curl -X POST http://localhost:8080/api/usuarios \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"nome": "Maria Lima", "email": "maria@distrischool.com", "senha": "segredo1",
       "perfil": "PROFESSOR", "referenciaId": 3}'
```

Swagger do serviço: `http://localhost:8080/usuarios/swagger-ui.html` (via gateway).

## Segredo do JWT

| Ambiente | Onde fica |
|---|---|
| Execução local / Docker Compose | Valor padrão de desenvolvimento em `application.properties` e no `docker-compose.yml` |
| minikube | Secret `jwt-secret`, gerado em `k8s/overlays/minikube/kustomization.yaml` |
| Nuvem | Deve vir de um cofre (AWS Secrets Manager / Azure Key Vault), nunca do repositório |

O segredo precisa ter pelo menos 32 bytes e ser **igual** no usuarios-service, no api-gateway e no
notificacao-service; se forem diferentes, todo token é recusado com `401`.

## Próximos passos possíveis

- Criar a conta automaticamente quando um aluno ou professor for cadastrado (consumindo
  `student.created` do Kafka).
- Tela de administração de usuários no frontend.
- Restringir o PROFESSOR às próprias turmas usando o `referenciaId`.
