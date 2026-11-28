package com.distrischool.notificacao.email;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.ZoneId;

/**
 * @param remetente endereço do remetente, aceita a forma {@code Nome <endereco>} ({@code MAIL_REMETENTE})
 * @param fuso      fuso horário em que o horário de expiração aparece no e-mail
 */
@ConfigurationProperties(prefix = "notificacao.email")
public record EmailProperties(String remetente, ZoneId fuso) {

    public EmailProperties {
        if (remetente == null || remetente.isBlank()) {
            throw new IllegalArgumentException("notificacao.email.remetente é obrigatório");
        }
        if (fuso == null) {
            fuso = ZoneId.of("America/Sao_Paulo");
        }
    }
}
