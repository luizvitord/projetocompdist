package com.distrischool.gestao_administrativa.calendario;

import java.time.LocalDate;

public record EventoCalendarioResponse(
        Long id,
        String titulo,
        String descricao,
        TipoEventoCalendario tipo,
        LocalDate dataInicio,
        LocalDate dataFim,
        Long turmaId,
        String turmaCodigo,
        String turmaNome
) {

    public static EventoCalendarioResponse from(EventoCalendario evento) {
        var turma = evento.getTurma();
        return new EventoCalendarioResponse(evento.getId(), evento.getTitulo(), evento.getDescricao(), evento.getTipo(),
                evento.getDataInicio(), evento.getDataFim(),
                turma != null ? turma.getId() : null,
                turma != null ? turma.getCodigo() : null,
                turma != null ? turma.getNome() : null);
    }
}
