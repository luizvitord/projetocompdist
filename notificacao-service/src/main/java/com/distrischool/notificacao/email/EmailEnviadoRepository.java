package com.distrischool.notificacao.email;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Registro dos e-mails enviados, pela chave {@code event_id}. Via JDBC por causa do
 * {@code ON CONFLICT DO NOTHING}; o {@link JdbcTemplate} participa da transação em andamento.
 */
@Repository
@RequiredArgsConstructor
public class EmailEnviadoRepository {

    public static final String TIPO_REDEFINICAO_SENHA = "REDEFINICAO_SENHA";

    private final JdbcTemplate jdbc;

    /**
     * Registra o envio do evento, a menos que ele já tenha sido registrado. Uma reentrega
     * simultânea espera o commit (ou o rollback) da primeira, por causa da chave primária.
     *
     * @return {@code true} se o registro é novo (o e-mail deve ser enviado)
     */
    public boolean registrarSeNovo(UUID eventId, String tipo, Long usuarioId, Instant enviadoEm) {
        int inseridas = jdbc.update("""
                        INSERT INTO email_enviado (event_id, tipo, usuario_id, enviado_em)
                        VALUES (?, ?, ?, ?)
                        ON CONFLICT (event_id) DO NOTHING
                        """,
                eventId, tipo, usuarioId, OffsetDateTime.ofInstant(enviadoEm, ZoneOffset.UTC));
        return inseridas == 1;
    }
}
