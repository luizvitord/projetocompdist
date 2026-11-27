-- E-mails já enviados, para não repetir o envio quando o Kafka entrega o mesmo evento de novo.
-- A chave é o eventId do evento de origem (o password.reset.requested tem id próprio). Por
-- minimização (LGPD), a tabela não guarda o endereço, o nome nem o link: só ids e o horário.

CREATE TABLE email_enviado (
    event_id    UUID         PRIMARY KEY,
    tipo        VARCHAR(30)  NOT NULL,
    usuario_id  BIGINT       NOT NULL,
    enviado_em  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_email_enviado_tipo CHECK (tipo IN ('REDEFINICAO_SENHA'))
);

-- Limpeza ou consulta por período
CREATE INDEX idx_email_enviado_enviado_em ON email_enviado (enviado_em);
