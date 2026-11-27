package com.distrischool.gestao_administrativa.horario;

import com.distrischool.gestao_administrativa.common.RegraNegocioException;
import com.distrischool.gestao_administrativa.horario.RegrasHorario.Intervalo;
import com.distrischool.gestao_administrativa.professor.Professor;
import com.distrischool.gestao_administrativa.turma.Turma;
import com.distrischool.gestao_administrativa.turma.TurmaDisciplina;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Conflitos da grade (409 com quem conflita): a mesma turma, o mesmo professor (no mesmo ano letivo,
 * em qualquer turma) e a mesma sala (idem) não podem ter horários sobrepostos.
 * <p>
 * Deve rodar depois dos bloqueios de {@link HorarioService} (turma, professor e sala), na mesma
 * transação: assim dois cadastros simultâneos não passam os dois pela verificação.
 */
@Component
@RequiredArgsConstructor
public class VerificadorConflitos {

    private final HorarioAulaRepository repository;

    /**
     * @param ignorarId horário que está sendo editado (não conflita consigo mesmo); nulo na criação
     * @throws RegraNegocioException com a descrição do horário que conflita
     */
    public void verificar(TurmaDisciplina oferta, Intervalo intervalo, String sala, Long ignorarId) {
        Turma turma = oferta.getTurma();
        conflito(repository.daTurmaNoDia(turma.getId(), intervalo.dia()), intervalo, ignorarId)
                .ifPresent(h -> {
                    throw new RegraNegocioException("A turma " + turma.getCodigo() + " já tem aula de "
                            + nomeDisciplina(h) + " na " + RegrasHorario.descrever(Intervalo.de(h)));
                });

        Professor professor = oferta.getProfessor();
        if (professor != null) {
            conflito(repository.doProfessorNoDia(professor.getId(), turma.getAnoLetivo(), intervalo.dia()), intervalo, ignorarId)
                    .ifPresent(h -> {
                        throw conflitoDeProfessor(professor, h);
                    });
        }

        String salaNormalizada = RegrasHorario.normalizarSala(sala);
        if (salaNormalizada != null) {
            conflito(repository.daSalaNoDia(salaNormalizada, turma.getAnoLetivo(), intervalo.dia()), intervalo, ignorarId)
                    .ifPresent(h -> {
                        throw new RegraNegocioException("A sala " + h.getSala().trim() + " já está ocupada por "
                                + nomeDisciplina(h) + " na turma " + codigoTurma(h) + " na "
                                + RegrasHorario.descrever(Intervalo.de(h)));
                    });
        }
    }

    /**
     * Troca do professor de uma oferta que já tem horários: cada horário dela precisa caber na grade
     * do novo professor (os horários da própria oferta não contam).
     */
    public void verificarTrocaDeProfessor(TurmaDisciplina oferta, Professor novoProfessor) {
        if (novoProfessor == null || oferta.getId() == null) {
            return;
        }
        Integer anoLetivo = oferta.getTurma().getAnoLetivo();
        for (HorarioAula horario : repository.daOferta(oferta.getId())) {
            Intervalo intervalo = Intervalo.de(horario);
            repository.doProfessorNoDia(novoProfessor.getId(), anoLetivo, intervalo.dia()).stream()
                    .filter(h -> !Objects.equals(h.getTurmaDisciplina().getId(), oferta.getId()))
                    .filter(h -> RegrasHorario.sobrepoe(intervalo, Intervalo.de(h)))
                    .findFirst()
                    .ifPresent(h -> {
                        throw conflitoDeProfessor(novoProfessor, h);
                    });
        }
    }

    private static Optional<HorarioAula> conflito(List<HorarioAula> candidatos, Intervalo intervalo, Long ignorarId) {
        return candidatos.stream()
                .filter(h -> !Objects.equals(h.getId(), ignorarId))
                .filter(h -> RegrasHorario.sobrepoe(intervalo, Intervalo.de(h)))
                .findFirst();
    }

    private static RegraNegocioException conflitoDeProfessor(Professor professor, HorarioAula h) {
        return new RegraNegocioException("O professor " + professor.getNome() + " já tem aula de " + nomeDisciplina(h)
                + " na turma " + codigoTurma(h) + " na " + RegrasHorario.descrever(Intervalo.de(h)));
    }

    private static String nomeDisciplina(HorarioAula h) {
        return h.getTurmaDisciplina().getDisciplina().getNome();
    }

    private static String codigoTurma(HorarioAula h) {
        return h.getTurmaDisciplina().getTurma().getCodigo();
    }
}
