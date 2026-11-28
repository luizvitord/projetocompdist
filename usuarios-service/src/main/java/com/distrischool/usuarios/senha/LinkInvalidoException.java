package com.distrischool.usuarios.senha;

/**
 * Token inexistente, vencido, já usado ou de usuário desativado: a mesma mensagem para todos os
 * casos, para não revelar qual deles aconteceu.
 */
public class LinkInvalidoException extends RuntimeException {

    public static final String MENSAGEM = "Link inválido ou expirado";

    public LinkInvalidoException() {
        super(MENSAGEM);
    }
}
