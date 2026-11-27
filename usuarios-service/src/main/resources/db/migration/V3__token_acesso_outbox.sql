-- Tokens de acesso de uso único enviados por e-mail (por enquanto, só a redefinição de senha).
-- Só o SHA-256 do token é gravado: quem lê o banco não consegue usar um link ainda válido.

CREATE TABLE token_acesso (
    id          BIGSERIAL    PRIMARY KEY,
    usuario_id  BIGINT       NOT NULL REFERENCES usuario (id),
    -- Novos tipos (ex.: VERIFICACAO_EMAIL) entram por uma migration que troca a constraint
    tipo        VARCHAR(30)  NOT NULL,
    -- SHA-256 do token, em hexadecimal minúsculo
    token_hash  CHAR(64)     NOT NULL,
    expira_em   TIMESTAMPTZ  NOT NULL,
    -- Preenchido quando o token é usado ou invalidado por um pedido mais novo
    usado_em    TIMESTAMPTZ,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_token_acesso_hash UNIQUE (token_hash),
    CONSTRAINT ck_token_acesso_tipo CHECK (tipo IN ('REDEFINICAO_SENHA'))
);

-- Invalidação dos tokens ainda não usados de um usuário, a cada novo pedido
CREATE INDEX idx_token_acesso_usuario_pendentes ON token_acesso (usuario_id, tipo) WHERE usado_em IS NULL;

-- Transactional outbox, igual à dos outros serviços: os eventos são gravados na mesma transação da
-- operação de negócio e publicados no Kafka depois, pelo OutboxRelay.
CREATE TABLE outbox_evento (
    id            BIGSERIAL     PRIMARY KEY,
    topico        VARCHAR(255)  NOT NULL,
    chave         VARCHAR(255)  NOT NULL,
    -- json (e não jsonb) guarda o texto exatamente como foi serializado
    payload       JSON          NOT NULL,
    criado_em     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    publicado_em  TIMESTAMPTZ,
    tentativas    INTEGER       NOT NULL DEFAULT 0,
    ultimo_erro   TEXT,
    CONSTRAINT ck_outbox_evento_tentativas CHECK (tentativas >= 0)
);

CREATE INDEX idx_outbox_evento_pendentes ON outbox_evento (id) WHERE publicado_em IS NULL;
CREATE INDEX idx_outbox_evento_publicado_em ON outbox_evento (publicado_em) WHERE publicado_em IS NOT NULL;
