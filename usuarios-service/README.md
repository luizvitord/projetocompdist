# usuarios-service

Serviço de Usuários do DistriSchool: guarda as contas, confere a senha no login e emite o JWT que
o `api-gateway` valida. Também cuida da recuperação de senha pelo próprio usuário. Perfis,
permissões e o conteúdo do token estão em [docs/AUTENTICACAO.md](../docs/AUTENTICACAO.md).

| | |
|---|---|
| Porta | `8083` (`SERVER_PORT`) |
| Banco | `usuarios` (`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`; padrão `jdbc:postgresql://localhost:15434/usuarios`) |
| JWT | `JWT_SECRET` (pelo menos 32 bytes, igual ao do gateway e do notificacao-service), `JWT_VALIDADE` (padrão `8h`) |
| Kafka | `KAFKA_BOOTSTRAP_SERVERS` (padrão `localhost:9092`), só como produtor, pela outbox |
| Portal | `FRONTEND_URL` (padrão `http://localhost:5173`), usado no link de redefinição de senha |
| Swagger | `/usuarios/swagger-ui.html` e `/usuarios/v3/api-docs` |

## Endpoints

| Rota | Acesso no gateway | Descrição |
|---|---|---|
| `POST /api/auth/login` | livre, 10 por minuto por IP | Login; devolve o JWT |
| `POST /api/auth/esqueci-senha` `{ email }` | livre, 10 a cada 15 min por IP | Pede o link de redefinição; sempre `202` |
| `POST /api/auth/redefinir-senha` `{ token, senha }` | livre, 10 a cada 15 min por IP | Troca a senha com o token do link; `204` ou `400` |
| `/api/usuarios/**` | só ADMIN | Cadastro, edição, busca, troca de senha pela coordenação e exclusão lógica |
| `GET /interno/sessoes/{id}` | não tem rota no gateway | Versão da sessão, consultada pelo gateway e pelo notificacao-service |

## Recuperação de senha

```
Portal /esqueci-senha ──POST /api/auth/esqueci-senha──> usuarios-service
                                                          │ usuário ativo? gera o token, grava o SHA-256,
                                                          │ invalida os links anteriores e grava o evento
                                                          │ na outbox (mesma transação)
                                                          └─ OutboxRelay ──> Kafka password.reset.requested
                                                                                  │
                                       notificacao-service (Spring Cloud Stream) <┘
                                         │ idempotente pelo eventId (tabela email_enviado)
                                         └─ SMTP (Mailpit no desenvolvimento) ──> e-mail com o link

Portal /redefinir-senha?token=... ──POST /api/auth/redefinir-senha──> usuarios-service
                                                          │ token existe, não venceu e não foi usado?
                                                          └─ grava o BCrypt da senha, marca o token como
                                                             usado e incrementa a versão da sessão
```

- **Não revela quem está cadastrado.** O pedido responde sempre `202` com a mesma mensagem ("Se o
  e-mail estiver cadastrado, você receberá um link para redefinir a senha."). Para um e-mail
  inexistente ou um usuário desativado, nada é gravado nem enviado.
- **Token.** 32 bytes do `SecureRandom`, em base64url (43 caracteres). A tabela `token_acesso`
  (migration V3) guarda só o SHA-256 dele, com índice único; o tipo (`REDEFINICAO_SENHA`) tem um
  `CHECK` que uma migration futura amplia para `VERIFICACAO_EMAIL`.
- **Validade.** `seguranca.redefinicao-senha.validade=30m`. Um pedido novo marca os links
  anteriores ainda não usados como usados, então só o último vale. A linha do usuário é
  bloqueada (`SELECT ... FOR UPDATE`) durante o pedido: dois pedidos simultâneos não deixam dois
  links válidos.
- **Redefinição.** A senha segue as regras do cadastro (6 a 72 caracteres). Token inexistente,
  vencido, já usado ou de usuário desativado responde `400` com a mesma mensagem, "Link inválido ou
  expirado". Com um token válido, numa só transação: grava o hash BCrypt, marca o token como usado
  (a linha do token fica bloqueada, então ele não é usado duas vezes em paralelo) e chama
  `invalidarSessoesExistentes()`. O gateway passa a recusar com `401` os JWT emitidos antes.
- **Evento `password.reset.requested`** (chave `usuarioId`, JSON sem cabeçalhos de tipo):

  ```json
  {
    "eventId": "3f2c1d7e-9a4b-4c1e-8f00-1234567890ab",
    "occurredAt": "2026-11-27T12:00:00Z",
    "usuarioId": 12,
    "nome": "Ana Souza",
    "email": "ana@escola.test",
    "linkRedefinicao": "http://localhost:5173/redefinir-senha?token=...",
    "expiraEm": "2026-11-27T12:30:00Z"
  }
  ```

  O `eventId` serve para o notificacao-service não enviar o mesmo e-mail duas vezes.
- **Outbox.** Mesmo padrão do gestao-escolar-service (`event/`): o evento é gravado em
  `outbox_evento` junto com o token, e o `OutboxRelay` o publica depois do commit. Com o Kafka fora
  do ar, o pedido responde normalmente e o e-mail sai quando o Kafka voltar. O gauge
  `outbox.eventos.pendentes` aparece no `/actuator/prometheus`.

### Risco aceito: o token em texto puro no Kafka

O e-mail precisa do link, então o token viaja em texto puro no tópico `password.reset.requested`
(e na DLT, se o envio falhar). Quem lê o tópico consegue redefinir a senha **até o link vencer**.
O risco foi aceito porque o token é de uso único, vence em 30 minutos e é invalidado por um pedido
novo, e porque o Kafka só é acessível na rede interna (no Kubernetes, um Service `ClusterIP`, fora do Ingress). O banco guarda só o
hash. Para reduzir a janela, a outbox apaga os eventos publicados depois de 1 hora
(`outbox.limpeza.retencao=1h`), e o notificacao-service não envia um evento que chega depois de
vencido. Numa versão para produção, o tópico teria ACL restrita ao notificacao-service e retenção
curta.

**LGPD.** Os logs trazem só o id do usuário e o número de links invalidados, nunca o e-mail, o
nome ou o token.

## Testes

```sh
./mvnw test
```

- Unitários: geração e hash do token, validade de 30 minutos, invalidação dos anteriores, mesma
  resposta para e-mail inexistente ou usuário desativado, uso único, token vencido, sessões
  derrubadas (`RecuperacaoSenhaServiceTest`, `GeradorTokenTest`), controller (`RecuperacaoSenhaControllerTest`)
  e o relay da outbox (`OutboxRelayTest`).
- PostgreSQL 17 real (Testcontainers; sem Docker, pulados): schema da V3 validado pelo Hibernate,
  repositório de tokens, índice único do hash, `CHECK` do tipo, evento gravado na outbox na mesma
  transação e só o último link válido (`RecuperacaoSenhaPostgresTest`).
