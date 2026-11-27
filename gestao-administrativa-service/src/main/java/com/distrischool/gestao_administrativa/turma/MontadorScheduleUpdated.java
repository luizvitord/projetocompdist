package com.distrischool.gestao_administrativa.turma;

import com.distrischool.gestao_administrativa.event.ScheduleUpdatedEvent;
import com.distrischool.gestao_administrativa.event.ScheduleUpdatedEvent.Acao;
import com.distrischool.gestao_administrativa.horario.DiaSemana;
import com.distrischool.gestao_administrativa.horario.HorarioAula;
import com.distrischool.gestao_administrativa.horario.HorarioAulaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Monta o {@code schedule.updated} com o estado atual da turma: ofertas e grade de horários. Usado
 * pelo {@link TurmaService} (turma e ofertas) e pelo HorarioService (grade).
 */
@Component
@RequiredArgsConstructor
public class MontadorScheduleUpdated {

    private static final Comparator<ScheduleUpdatedEvent.HorarioGrade> ORDEM_DA_GRADE =
            Comparator.comparing((ScheduleUpdatedEvent.HorarioGrade h) -> DiaSemana.valueOf(h.diaSemana()))
                    .thenComparing(ScheduleUpdatedEvent.HorarioGrade::horaInicio)
                    .thenComparing(ScheduleUpdatedEvent.HorarioGrade::horarioId);

    private final HorarioAulaRepository horarioRepository;

    public ScheduleUpdatedEvent montar(Turma turma, Acao acao) {
        List<ScheduleUpdatedEvent.DisciplinaOfertada> disciplinas = turma.getDisciplinas().stream()
                .map(td -> new ScheduleUpdatedEvent.DisciplinaOfertada(
                        td.getDisciplina().getId(),
                        td.getDisciplina().getCodigo(),
                        td.getDisciplina().getNome(),
                        td.getProfessor() != null ? td.getProfessor().getId() : null))
                .sorted(Comparator.comparing(ScheduleUpdatedEvent.DisciplinaOfertada::codigo))
                .toList();

        // Só os horários das ofertas atuais: uma oferta recém-retirada ainda pode ter linhas no banco
        // até o flush (a remoção delas é em cascata no banco)
        Set<Long> ofertasAtuais = turma.getDisciplinas().stream()
                .map(TurmaDisciplina::getId)
                .collect(Collectors.toSet());
        List<ScheduleUpdatedEvent.HorarioGrade> horarios = turma.getId() == null ? List.of()
                : horarioRepository.daTurma(turma.getId()).stream()
                .filter(h -> ofertasAtuais.contains(h.getTurmaDisciplina().getId()))
                .map(MontadorScheduleUpdated::paraEvento)
                .sorted(ORDEM_DA_GRADE)
                .toList();

        return new ScheduleUpdatedEvent(
                turma.getId(), turma.getCodigo(), turma.getNome(), turma.getAnoLetivo(),
                turma.getTurno().name(), turma.getCapacidade(), disciplinas, acao, Instant.now(), horarios);
    }

    private static ScheduleUpdatedEvent.HorarioGrade paraEvento(HorarioAula h) {
        return new ScheduleUpdatedEvent.HorarioGrade(h.getId(), h.getTurmaDisciplina().getDisciplina().getId(),
                h.getDiaSemana().name(), h.getHoraInicio(), h.getHoraFim(), h.getSala());
    }
}
