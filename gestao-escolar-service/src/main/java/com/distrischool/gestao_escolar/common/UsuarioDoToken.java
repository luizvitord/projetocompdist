package com.distrischool.gestao_escolar.common;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Id do usuário ({@code sub}) do JWT repassado pelo api-gateway, só para registro em log (auditoria
 * das exportações). A assinatura não é conferida aqui: o gateway já validou o token e é a única
 * entrada das APIs. Nunca use este valor para decidir permissões.
 */
public final class UsuarioDoToken {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String DESCONHECIDO = "desconhecido";

    private UsuarioDoToken() {
    }

    public static String id(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return DESCONHECIDO;
        }
        String[] partes = authorization.substring(7).trim().split("\\.");
        if (partes.length < 2) {
            return DESCONHECIDO;
        }
        try {
            JsonNode claims = JSON.readTree(new String(Base64.getUrlDecoder().decode(partes[1]), StandardCharsets.UTF_8));
            JsonNode sub = claims.get("sub");
            return sub != null && sub.isValueNode() && sub.asString().matches("\\d{1,19}") ? sub.asString() : DESCONHECIDO;
        } catch (RuntimeException ex) {
            return DESCONHECIDO;
        }
    }
}
