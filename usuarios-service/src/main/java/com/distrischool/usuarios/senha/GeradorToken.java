package com.distrischool.usuarios.senha;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/** Tokens aleatórios de 32 bytes (256 bits), em base64url sem padding (43 caracteres). */
@Component
public class GeradorToken {

    static final int BYTES = 32;

    private final SecureRandom random = new SecureRandom();

    /** @param token valor enviado ao usuário; @param hash o que vai para o banco */
    public record TokenGerado(String token, String hash) {
    }

    public TokenGerado gerar() {
        byte[] bytes = new byte[BYTES];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        return new TokenGerado(token, hash(token));
    }

    /** SHA-256 do token, em hexadecimal minúsculo (64 caracteres). */
    public static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 indisponível na JVM", ex);
        }
    }
}
