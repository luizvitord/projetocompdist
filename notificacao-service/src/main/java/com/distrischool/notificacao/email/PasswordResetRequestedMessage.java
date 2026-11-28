package com.distrischool.notificacao.email;

import java.time.Instant;
import java.util.UUID;

/**
 * Evento {@code password.reset.requested} do usuarios-service, lido sem depender das classes dele
 * (campos desconhecidos são ignorados). Tem nome, e-mail e o link com o token em texto puro:
 * nunca registre este objeto em log.
 */
public record PasswordResetRequestedMessage(
        UUID eventId,
        Instant occurredAt,
        Long usuarioId,
        String nome,
        String email,
        String linkRedefinicao,
        Instant expiraEm
) {

    /** Sem o nome, o e-mail e o link, os dados pessoais não vão parar em {@code toString()}. */
    @Override
    public String toString() {
        return "PasswordResetRequestedMessage[eventId=" + eventId + ", usuarioId=" + usuarioId + "]";
    }
}
