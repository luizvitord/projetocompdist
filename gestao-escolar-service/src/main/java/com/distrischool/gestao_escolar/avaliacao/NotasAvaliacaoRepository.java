package com.distrischool.gestao_escolar.avaliacao;

import com.distrischool.gestao_escolar.matricula.StatusMatricula;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

/** Consultas de leitura das notas, feitas direto no banco (junções e agregações em SQL). */
@Repository
@RequiredArgsConstructor
public class NotasAvaliacaoRepository {

    private final JdbcTemplate jdbc;

    /** Matrícula da turma com a nota dela na avaliação ({@code notaId} e {@code valor} nulos = pendente). */
    public record LinhaNota(Long matriculaId, Long alunoId, String matriculaAluno, String alunoNome,
                            StatusMatricula statusMatricula, Long notaId, BigDecimal valor) {
    }

    /**
     * Matrículas ATIVA da turma (podem receber nota) e as que já têm nota nesta avaliação, mesmo
     * encerradas depois. Ordem: nome do aluno (sem acentos) e, no empate, a matrícula mais antiga.
     */
    public List<LinhaNota> notasDaAvaliacao(Long avaliacaoId, Long turmaId) {
        return jdbc.query("""
                        SELECT m.id AS matricula_id, m.aluno_id, a.matricula AS numero, a.nome, m.status,
                               n.id AS nota_id, n.valor
                          FROM matricula m
                          JOIN aluno a ON a.id = m.aluno_id
                          LEFT JOIN nota n ON n.matricula_id = m.id AND n.avaliacao_id = ?
                         WHERE m.turma_id = ? AND (m.status = 'ATIVA' OR n.id IS NOT NULL)
                         ORDER BY lower(unaccent(a.nome)), m.id
                        """,
                (rs, linha) -> new LinhaNota(rs.getLong("matricula_id"), rs.getLong("aluno_id"), rs.getString("numero"),
                        rs.getString("nome"), StatusMatricula.valueOf(rs.getString("status")),
                        (Long) rs.getObject("nota_id", Long.class), rs.getBigDecimal("valor")),
                avaliacaoId, turmaId);
    }
}
