package com.distrischool.gestao_administrativa.horario;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalTime;

/**
 * Uma aula semanal de uma disciplina ofertada na turma. O professor é o da oferta.
 *
 * @param disciplinaId disciplina ofertada na turma (a oferta é a turma + esta disciplina)
 * @param horaInicio   {@code HH:mm}
 * @param horaFim      {@code HH:mm}, depois de {@code horaInicio}
 * @param sala         opcional
 */
public record HorarioRequest(
        @NotNull @Positive Long disciplinaId,
        @NotNull DiaSemana diaSemana,
        @NotNull LocalTime horaInicio,
        @NotNull LocalTime horaFim,
        @Size(max = 30) String sala
) {

    /**
     * Aparece em {@code erros.intervaloValido} quando a aula termina antes de começar (ou na mesma
     * hora). O nome não pode ser o de um campo do JSON: o {@code @JsonIgnore} esconderia o campo.
     */
    @JsonIgnore
    @AssertTrue(message = "a hora de fim deve ser depois da hora de início")
    public boolean isIntervaloValido() {
        return horaInicio == null || horaFim == null || horaFim.isAfter(horaInicio);
    }
}
