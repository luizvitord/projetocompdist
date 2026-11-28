package com.distrischool.gestao_administrativa.horario;

import com.distrischool.gestao_administrativa.common.RecursoNaoEncontradoException;
import com.distrischool.gestao_administrativa.professor.Professor;
import com.distrischool.gestao_administrativa.professor.ProfessorRepository;
import com.distrischool.gestao_administrativa.turma.Turma;
import com.distrischool.gestao_administrativa.turma.TurmaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bloqueios que serializam as alterações da grade, dentro da transação (liberados no commit ou no
 * rollback). Sem eles, dois cadastros simultâneos poderiam passar os dois pela verificação de
 * conflitos e gravar horários sobrepostos.
 * <p>
 * Ordem fixa em todas as operações, para não haver deadlock: turma, depois professor, depois sala.
 * A turma e o professor são linhas existentes ({@code SELECT ... FOR UPDATE}); a sala não tem
 * tabela, então usa um advisory lock do PostgreSQL pela chave "ano letivo + sala".
 */
@Component
@RequiredArgsConstructor
public class BloqueiosGrade {

    private final TurmaRepository turmaRepository;
    private final ProfessorRepository professorRepository;
    private final JdbcTemplate jdbc;

    @Transactional(propagation = Propagation.MANDATORY)
    public Turma turma(Long turmaId) {
        return turmaRepository.travar(turmaId).orElseThrow(() -> new RecursoNaoEncontradoException("Turma", turmaId));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void professor(Professor professor) {
        if (professor != null) {
            professorRepository.travar(professor.getId());
        }
    }

    /** {@code sala} já normalizada; nula = sem bloqueio. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void sala(Integer anoLetivo, String sala) {
        if (sala != null) {
            jdbc.queryForObject("SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtext(?))) bloqueio",
                    Integer.class, "sala:" + anoLetivo + ":" + sala);
        }
    }
}
