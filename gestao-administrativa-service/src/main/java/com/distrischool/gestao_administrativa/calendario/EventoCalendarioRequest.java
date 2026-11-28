package com.distrischool.gestao_administrativa.calendario;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/** {@code turmaId} vazio = evento da escola inteira. */
public record EventoCalendarioRequest(
        @NotBlank @Size(max = 150) String titulo,
        @Size(max = 1000) String descricao,
        @NotNull TipoEventoCalendario tipo,
        @NotNull LocalDate dataInicio,
        @NotNull LocalDate dataFim,
        @Positive Long turmaId
) {

    /** Aparece em {@code erros.periodoValido} (o nome não pode ser o de um campo do JSON). */
    @JsonIgnore
    @AssertTrue(message = "a data de fim deve ser igual ou posterior à data de início")
    public boolean isPeriodoValido() {
        return dataInicio == null || dataFim == null || !dataFim.isBefore(dataInicio);
    }
}
