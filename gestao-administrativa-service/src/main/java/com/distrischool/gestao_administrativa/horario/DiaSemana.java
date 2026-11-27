package com.distrischool.gestao_administrativa.horario;

/** Dias letivos da grade, na ordem da semana. */
public enum DiaSemana {
    SEGUNDA("segunda"),
    TERCA("terça"),
    QUARTA("quarta"),
    QUINTA("quinta"),
    SEXTA("sexta"),
    SABADO("sábado");

    private final String rotulo;

    DiaSemana(String rotulo) {
        this.rotulo = rotulo;
    }

    /** Nome em minúsculas, para as mensagens ("na segunda, 07:00–08:00"). */
    public String rotulo() {
        return rotulo;
    }
}
