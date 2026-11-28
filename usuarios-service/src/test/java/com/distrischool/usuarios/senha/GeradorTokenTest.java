package com.distrischool.usuarios.senha;

import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class GeradorTokenTest {

    private final GeradorToken gerador = new GeradorToken();

    @Test
    void tokenTem32BytesEmBase64UrlSemPadding() {
        GeradorToken.TokenGerado gerado = gerador.gerar();

        assertThat(gerado.token()).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(Base64.getUrlDecoder().decode(gerado.token())).hasSize(GeradorToken.BYTES);
    }

    @Test
    void hashESha256EmHexadecimalDoToken() {
        GeradorToken.TokenGerado gerado = gerador.gerar();

        assertThat(gerado.hash()).hasSize(64).matches("[0-9a-f]+").isEqualTo(GeradorToken.hash(gerado.token()));
        assertThat(gerado.hash()).isNotEqualTo(gerado.token());
        // Vetor conhecido: SHA-256("abc")
        assertThat(GeradorToken.hash("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void tokensNaoSeRepetem() {
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            tokens.add(gerador.gerar().token());
        }
        assertThat(tokens).hasSize(1000);
    }
}
