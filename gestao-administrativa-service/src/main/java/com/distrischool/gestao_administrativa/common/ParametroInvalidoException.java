package com.distrischool.gestao_administrativa.common;

/** Parâmetro de consulta fora do esperado: 400 com {@code erros.<parametro>}, como a validação. */
public class ParametroInvalidoException extends RuntimeException {

    private final String parametro;

    public ParametroInvalidoException(String parametro, String mensagem) {
        super(mensagem);
        this.parametro = parametro;
    }

    public String parametro() {
        return parametro;
    }
}
