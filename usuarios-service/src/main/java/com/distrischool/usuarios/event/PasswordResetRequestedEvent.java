package com.distrischool.usuarios.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Pedido de redefinição de senha de um usuário ativo. Chave da mensagem: {@code usuarioId}.
 * <p>
 * O payload tem dados pessoais (nome e e-mail) e o link com o token em texto puro, que só existe
 * aqui e no e-mail: o banco guarda apenas o hash. O token é de uso único e vence em
 * {@code expiraEm} (risco aceito, ver o README do serviço). Nunca registre este payload em log.
 *
 * @param eventId identificador do evento; o notificacao-service o usa para não enviar o mesmo
 *                e-mail duas vezes quando o Kafka entrega a mensagem de novo
 */
public record PasswordResetRequestedEvent(
        UUID eventId,
        Instant occurredAt,
        Long usuarioId,
        String nome,
        String email,
        String linkRedefinicao,
        Instant expiraEm
) {
}
