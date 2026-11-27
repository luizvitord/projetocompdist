package com.distrischool.gestao_escolar.common;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class UsuarioDoTokenTest {

    private static String token(String payload) {
        Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
        return "Bearer " + b64.encodeToString("{\"alg\":\"HS256\"}".getBytes(StandardCharsets.UTF_8)) + "."
                + b64.encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + ".assinatura";
    }

    @Test
    void leOSubDoTokenRepassadoPeloGateway() {
        assertThat(UsuarioDoToken.id(token("{\"sub\":\"12\",\"perfil\":\"ADMIN\"}"))).isEqualTo("12");
    }

    @Test
    void tokenAusenteMalFormadoOuComSubEstranhoViraDesconhecido() {
        assertThat(UsuarioDoToken.id(null)).isEqualTo("desconhecido");
        assertThat(UsuarioDoToken.id("Basic abc")).isEqualTo("desconhecido");
        assertThat(UsuarioDoToken.id("Bearer semPontos")).isEqualTo("desconhecido");
        assertThat(UsuarioDoToken.id("Bearer a.%%%.c")).isEqualTo("desconhecido");
        // Um sub que não é número não vai para o log como veio
        assertThat(UsuarioDoToken.id(token("{\"sub\":\"ana@escola.test\"}"))).isEqualTo("desconhecido");
    }
}
