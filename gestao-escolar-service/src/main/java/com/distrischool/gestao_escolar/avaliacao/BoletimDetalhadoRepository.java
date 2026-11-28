package com.distrischool.gestao_escolar.avaliacao;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

/**
 * Avaliações do aluno no ano letivo com a nota de cada uma, numa única consulta. Usa a mesma regra do
 * {@link BoletimService}: entram as avaliações das turmas das matrículas do aluno no ano (inclusive
 * encerradas) que têm nota dele ou cuja data cai no período de uma matrícula naquela turma; se ele
 * teve duas matrículas na mesma turma, vale a nota da mais recente. As contagens por disciplina e
 * bimestre saem do banco (funções de janela).
 */
@Repository
@RequiredArgsConstructor
public class BoletimDetalhadoRepository {

    private final JdbcTemplate jdbc;

    public record LinhaAvaliacao(Long disciplinaId, String disciplinaCodigo, String disciplinaNome, int bimestre,
                                 long avaliacoesNoBimestre, long lancadasNoBimestre, Long avaliacaoId, Long turmaId,
                                 String turmaCodigo, TipoAvaliacao tipo, String descricao, java.time.LocalDate data,
                                 BigDecimal peso, BigDecimal notaMaxima, Long notaId, BigDecimal valor) {
    }

    /** Ordem: código da disciplina, bimestre, data e id da avaliação. */
    public List<LinhaAvaliacao> avaliacoesDoAluno(Long alunoId, Integer anoLetivo) {
        return jdbc.query("""
                        WITH mats AS (
                            SELECT id, turma_id, data_matricula, data_encerramento
                              FROM matricula
                             WHERE aluno_id = ? AND ano_letivo = ?
                        ), notas AS (
                            SELECT DISTINCT ON (n.avaliacao_id) n.avaliacao_id, n.id, n.valor
                              FROM nota n
                              JOIN mats m ON m.id = n.matricula_id
                             ORDER BY n.avaliacao_id, n.matricula_id DESC
                        )
                        SELECT a.disciplina_id, d.codigo AS disciplina_codigo, d.nome AS disciplina_nome, a.bimestre,
                               count(*) OVER (PARTITION BY a.disciplina_id, a.bimestre) AS avaliacoes_bimestre,
                               count(nt.id) OVER (PARTITION BY a.disciplina_id, a.bimestre) AS lancadas_bimestre,
                               a.id AS avaliacao_id, a.turma_id, t.codigo AS turma_codigo, a.tipo, a.descricao, a.data,
                               a.peso, a.nota_maxima, nt.id AS nota_id, nt.valor
                          FROM avaliacao a
                          JOIN turma_replica t ON t.id = a.turma_id
                          JOIN turma_disciplina_replica d ON d.turma_id = a.turma_id AND d.disciplina_id = a.disciplina_id
                          LEFT JOIN notas nt ON nt.avaliacao_id = a.id
                         WHERE a.turma_id IN (SELECT turma_id FROM mats)
                           AND (nt.id IS NOT NULL OR EXISTS (
                                SELECT 1 FROM mats m
                                 WHERE m.turma_id = a.turma_id AND a.data >= m.data_matricula
                                   AND (m.data_encerramento IS NULL OR a.data <= m.data_encerramento)))
                         ORDER BY d.codigo, a.disciplina_id, a.bimestre, a.data, a.id
                        """,
                (rs, linha) -> new LinhaAvaliacao(rs.getLong("disciplina_id"), rs.getString("disciplina_codigo"),
                        rs.getString("disciplina_nome"), rs.getInt("bimestre"), rs.getLong("avaliacoes_bimestre"),
                        rs.getLong("lancadas_bimestre"), rs.getLong("avaliacao_id"), rs.getLong("turma_id"),
                        rs.getString("turma_codigo"), TipoAvaliacao.valueOf(rs.getString("tipo")), rs.getString("descricao"),
                        rs.getObject("data", java.time.LocalDate.class), rs.getBigDecimal("peso"), rs.getBigDecimal("nota_maxima"),
                        rs.getObject("nota_id", Long.class), rs.getBigDecimal("valor")),
                alunoId, anoLetivo);
    }
}
