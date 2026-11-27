package com.distrischool.gestao_administrativa.event;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.time.LocalTime;
import java.util.List;

/**
 * Estado completo de uma turma, publicado em {@code schedule.updated} sempre que ela, suas
 * ofertas de disciplina ou a grade de horários mudam. {@code disciplinas} e {@code horarios} são as
 * listas atuais inteiras, não deltas; em {@link Acao#REMOVIDA} os campos trazem o último estado.
 * <p>
 * Este formato é um contrato com o gestao-escolar-service e o notificacao-service: campos podem
 * ser acrescentados, mas não removidos nem renomeados. {@code horarios} é opcional para os
 * consumidores (foi acrescentado depois; os atuais o ignoram).
 */
public record ScheduleUpdatedEvent(
        Long turmaId,
        String codigo,
        String nome,
        Integer anoLetivo,
        String turno,
        Integer capacidade,
        List<DisciplinaOfertada> disciplinas,
        Acao acao,
        Instant occurredAt,
        List<HorarioGrade> horarios
) {

    /** Sem grade de horários (lista vazia). */
    public ScheduleUpdatedEvent(Long turmaId, String codigo, String nome, Integer anoLetivo, String turno,
                                Integer capacidade, List<DisciplinaOfertada> disciplinas, Acao acao, Instant occurredAt) {
        this(turmaId, codigo, nome, anoLetivo, turno, capacidade, disciplinas, acao, occurredAt, List.of());
    }

    public record DisciplinaOfertada(Long disciplinaId, String codigo, String nome, Long professorId) {
    }

    /** Uma aula semanal da turma; {@code sala} pode ser nula. Horas no formato {@code HH:mm}. */
    public record HorarioGrade(
            Long horarioId,
            Long disciplinaId,
            String diaSemana,
            @JsonFormat(pattern = "HH:mm") LocalTime horaInicio,
            @JsonFormat(pattern = "HH:mm") LocalTime horaFim,
            String sala
    ) {
    }

    public enum Acao {
        CRIADA, ATUALIZADA, REMOVIDA
    }
}
