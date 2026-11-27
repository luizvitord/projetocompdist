package com.distrischool.usuarios.senha;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * @param validade    tempo até o link de redefinição vencer
 * @param frontendUrl endereço do portal; o link enviado por e-mail é
 *                    {@code <frontendUrl>/redefinir-senha?token=...}
 */
@ConfigurationProperties(prefix = "seguranca.redefinicao-senha")
public record RedefinicaoSenhaProperties(Duration validade, String frontendUrl) {

    public RedefinicaoSenhaProperties {
        if (validade == null || validade.isNegative() || validade.isZero()) {
            throw new IllegalArgumentException("seguranca.redefinicao-senha.validade deve ser positiva");
        }
        if (frontendUrl == null || frontendUrl.isBlank()) {
            throw new IllegalArgumentException("seguranca.redefinicao-senha.frontend-url é obrigatória");
        }
        frontendUrl = frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
    }
}
