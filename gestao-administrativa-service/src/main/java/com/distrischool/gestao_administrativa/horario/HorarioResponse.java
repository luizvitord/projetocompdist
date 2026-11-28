package com.distrischool.gestao_administrativa.horario;

import com.distrischool.gestao_administrativa.turma.TurmaDisciplina;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalTime;

/** Aula da grade com a turma, a disciplina, o professor da oferta e a sala. */
public record HorarioResponse(
        Long id,
        Long turmaId,
        String turmaCodigo,
        String turmaNome,
        Long disciplinaId,
        String disciplinaCodigo,
        String disciplinaNome,
        Long professorId,
        String professorNome,
        DiaSemana diaSemana,
        @JsonFormat(pattern = "HH:mm") LocalTime horaInicio,
        @JsonFormat(pattern = "HH:mm") LocalTime horaFim,
        String sala
) {

    public static HorarioResponse from(HorarioAula horario) {
        TurmaDisciplina oferta = horario.getTurmaDisciplina();
        return new HorarioResponse(
                horario.getId(),
                oferta.getTurma().getId(),
                oferta.getTurma().getCodigo(),
                oferta.getTurma().getNome(),
                oferta.getDisciplina().getId(),
                oferta.getDisciplina().getCodigo(),
                oferta.getDisciplina().getNome(),
                oferta.getProfessor() != null ? oferta.getProfessor().getId() : null,
                oferta.getProfessor() != null ? oferta.getProfessor().getNome() : null,
                horario.getDiaSemana(),
                horario.getHoraInicio(),
                horario.getHoraFim(),
                horario.getSala());
    }
}
