package com.distrischool.usuarios.usuario;

import org.springframework.data.jpa.domain.Specification;

import java.util.Locale;

/**
 * Filtros da listagem de usuários. Cada filtro só entra na consulta quando vem preenchido, em vez
 * de {@code :param is null} na JPQL: com o parâmetro nulo o PostgreSQL não sabe o tipo e a SQL
 * falhava com {@code function lower(bytea) does not exist}.
 */
final class UsuarioSpecifications {

    private static final char ESCAPE = '\\';

    private UsuarioSpecifications() {
    }

    static Specification<Usuario> ativoIgual(boolean ativo) {
        return (root, query, cb) -> cb.equal(root.get("ativo"), ativo);
    }

    static Specification<Usuario> perfilIgual(Perfil perfil) {
        return (root, query, cb) -> cb.equal(root.get("perfil"), perfil);
    }

    /** Nome ou email contêm o texto, sem diferenciar maiúsculas. {@code %} e {@code _} valem como texto. */
    static Specification<Usuario> busca(String busca) {
        String padrao = padraoLike(busca);
        return (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("nome")), padrao, ESCAPE),
                cb.like(cb.lower(root.get("email")), padrao, ESCAPE));
    }

    static String padraoLike(String busca) {
        String escapado = busca.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escapado + "%";
    }
}
