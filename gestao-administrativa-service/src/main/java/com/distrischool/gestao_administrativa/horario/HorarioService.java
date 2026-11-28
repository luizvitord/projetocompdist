package com.distrischool.gestao_administrativa.horario;

import com.distrischool.gestao_administrativa.common.RecursoNaoEncontradoException;
import com.distrischool.gestao_administrativa.event.ScheduleUpdatedEvent.Acao;
import com.distrischool.gestao_administrativa.horario.RegrasHorario.Intervalo;
import com.distrischool.gestao_administrativa.professor.ProfessorService;
import com.distrischool.gestao_administrativa.turma.MontadorScheduleUpdated;
import com.distrischool.gestao_administrativa.turma.Turma;
import com.distrischool.gestao_administrativa.turma.TurmaDisciplina;
import com.distrischool.gestao_administrativa.turma.TurmaRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Year;
import java.util.Comparator;
import java.util.List;

/**
 * Grade de horários das turmas e agenda dos professores.
 * <p>
 * Cada alteração bloqueia a turma, o professor da oferta e a sala ({@link BloqueiosGrade}), confere
 * os conflitos ({@link VerificadorConflitos}) e publica {@code schedule.updated} com a grade nova,
 * tudo na mesma transação (o evento vai pela outbox).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HorarioService {

    /** Ordem da semana (o dia é gravado como texto, então a ordem do banco seria alfabética). */
    static final Comparator<HorarioAula> ORDEM_DA_GRADE = Comparator
            .comparing(HorarioAula::getDiaSemana)
            .thenComparing(HorarioAula::getHoraInicio)
            .thenComparing(h -> h.getTurmaDisciplina().getTurma().getCodigo())
            .thenComparing(HorarioAula::getId);

    private final HorarioAulaRepository horarioRepository;
    private final TurmaRepository turmaRepository;
    private final ProfessorService professorService;
    private final BloqueiosGrade bloqueios;
    private final VerificadorConflitos verificador;
    private final MontadorScheduleUpdated montador;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<HorarioResponse> daTurma(Long turmaId) {
        if (!turmaRepository.existsById(turmaId)) {
            throw new RecursoNaoEncontradoException("Turma", turmaId);
        }
        return ordenar(horarioRepository.daTurma(turmaId));
    }

    /** Agenda semanal do professor no ano letivo (padrão: o ano corrente). */
    @Transactional(readOnly = true)
    public List<HorarioResponse> doProfessor(Long professorId, Integer anoLetivo) {
        professorService.obter(professorId);
        return ordenar(horarioRepository.doProfessor(professorId, anoOuCorrente(anoLetivo)));
    }

    @Transactional
    public HorarioResponse criar(Long turmaId, HorarioRequest request) {
        Turma turma = bloqueios.turma(turmaId);
        TurmaDisciplina oferta = oferta(turma, request.disciplinaId());
        conferir(turma, oferta, request, null);

        HorarioAula horario = new HorarioAula();
        aplicar(horario, oferta, request);
        horario = horarioRepository.save(horario);
        publicar(turma);
        log.info("Horário {} criado na turma {} (oferta {})", horario.getId(), turmaId, oferta.getId());
        return HorarioResponse.from(horario);
    }

    @Transactional
    public HorarioResponse atualizar(Long turmaId, Long horarioId, HorarioRequest request) {
        Turma turma = bloqueios.turma(turmaId);
        HorarioAula horario = obter(turmaId, horarioId);
        TurmaDisciplina oferta = oferta(turma, request.disciplinaId());
        // Antes de alterar a entidade: as consultas de conflito não podem ver o horário já mudado
        conferir(turma, oferta, request, horarioId);

        aplicar(horario, oferta, request);
        publicar(turma);
        log.info("Horário {} da turma {} alterado", horarioId, turmaId);
        return HorarioResponse.from(horario);
    }

    @Transactional
    public void excluir(Long turmaId, Long horarioId) {
        Turma turma = bloqueios.turma(turmaId);
        HorarioAula horario = obter(turmaId, horarioId);
        horarioRepository.delete(horario);
        horarioRepository.flush();
        publicar(turma);
        log.info("Horário {} da turma {} removido", horarioId, turmaId);
    }

    private void conferir(Turma turma, TurmaDisciplina oferta, HorarioRequest request, Long ignorarId) {
        String sala = RegrasHorario.normalizarSala(request.sala());
        bloqueios.professor(oferta.getProfessor());
        bloqueios.sala(turma.getAnoLetivo(), sala);
        verificador.verificar(oferta, new Intervalo(request.diaSemana(), request.horaInicio(), request.horaFim()),
                request.sala(), ignorarId);
    }

    private void publicar(Turma turma) {
        eventPublisher.publishEvent(montador.montar(turma, Acao.ATUALIZADA));
    }

    private HorarioAula obter(Long turmaId, Long horarioId) {
        return horarioRepository.daTurmaPorId(turmaId, horarioId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Horário na turma", horarioId));
    }

    private static TurmaDisciplina oferta(Turma turma, Long disciplinaId) {
        return turma.getDisciplinas().stream()
                .filter(td -> td.getDisciplina().getId().equals(disciplinaId))
                .findFirst()
                .orElseThrow(() -> new RecursoNaoEncontradoException("Disciplina ofertada na turma " + turma.getCodigo(),
                        disciplinaId));
    }

    private static void aplicar(HorarioAula horario, TurmaDisciplina oferta, HorarioRequest request) {
        horario.setTurmaDisciplina(oferta);
        horario.setDiaSemana(request.diaSemana());
        horario.setHoraInicio(request.horaInicio());
        horario.setHoraFim(request.horaFim());
        horario.setSala(request.sala() == null || request.sala().isBlank() ? null : request.sala().trim());
    }

    private Integer anoOuCorrente(Integer anoLetivo) {
        return anoLetivo != null ? anoLetivo : Year.now(clock).getValue();
    }

    private static List<HorarioResponse> ordenar(List<HorarioAula> horarios) {
        return horarios.stream().sorted(ORDEM_DA_GRADE).map(HorarioResponse::from).toList();
    }
}
