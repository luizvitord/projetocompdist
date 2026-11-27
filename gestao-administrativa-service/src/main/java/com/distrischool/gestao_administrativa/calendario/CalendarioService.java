package com.distrischool.gestao_administrativa.calendario;

import com.distrischool.gestao_administrativa.common.ParametroInvalidoException;
import com.distrischool.gestao_administrativa.common.RecursoNaoEncontradoException;
import com.distrischool.gestao_administrativa.turma.Turma;
import com.distrischool.gestao_administrativa.turma.TurmaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** Calendário escolar: feriados, recessos, reuniões, eventos e início/fim de bimestre. */
@Service
@RequiredArgsConstructor
public class CalendarioService {

    /** Uma consulta cobre no máximo pouco mais de um ano (a tela pede um mês por vez). */
    static final long MAXIMO_DIAS = 400;

    private final EventoCalendarioRepository repository;
    private final TurmaRepository turmaRepository;

    /** Eventos que cruzam o período; com {@code turmaId}, os da turma e os da escola inteira. */
    @Transactional(readOnly = true)
    public List<EventoCalendarioResponse> buscar(LocalDate inicio, LocalDate fim, Long turmaId) {
        if (fim.isBefore(inicio)) {
            throw new ParametroInvalidoException("fim", "deve ser igual ou posterior ao início");
        }
        if (ChronoUnit.DAYS.between(inicio, fim) > MAXIMO_DIAS) {
            throw new ParametroInvalidoException("fim", "o período pode ter no máximo " + MAXIMO_DIAS + " dias");
        }
        List<EventoCalendario> eventos = turmaId == null
                ? repository.doPeriodo(inicio, fim)
                : repository.doPeriodoDaTurma(inicio, fim, turmaId);
        return eventos.stream().map(EventoCalendarioResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public EventoCalendarioResponse buscarPorId(Long id) {
        return EventoCalendarioResponse.from(obter(id));
    }

    @Transactional
    public EventoCalendarioResponse criar(EventoCalendarioRequest request) {
        EventoCalendario evento = new EventoCalendario();
        aplicar(evento, request);
        return EventoCalendarioResponse.from(repository.save(evento));
    }

    @Transactional
    public EventoCalendarioResponse atualizar(Long id, EventoCalendarioRequest request) {
        EventoCalendario evento = obter(id);
        aplicar(evento, request);
        return EventoCalendarioResponse.from(evento);
    }

    @Transactional
    public void excluir(Long id) {
        repository.delete(obter(id));
    }

    private void aplicar(EventoCalendario evento, EventoCalendarioRequest request) {
        evento.setTitulo(request.titulo().trim());
        evento.setDescricao(request.descricao() == null || request.descricao().isBlank() ? null : request.descricao().trim());
        evento.setTipo(request.tipo());
        evento.setDataInicio(request.dataInicio());
        evento.setDataFim(request.dataFim());
        evento.setTurma(request.turmaId() == null ? null : turma(request.turmaId()));
    }

    private Turma turma(Long turmaId) {
        return turmaRepository.findById(turmaId).orElseThrow(() -> new RecursoNaoEncontradoException("Turma", turmaId));
    }

    private EventoCalendario obter(Long id) {
        return repository.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Evento do calendário", id));
    }
}
