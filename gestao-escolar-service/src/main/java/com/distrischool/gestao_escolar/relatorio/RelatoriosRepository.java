package com.distrischool.gestao_escolar.relatorio;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

/** Agregações dos relatórios gerais, feitas no banco ({@code GROUP BY} e {@code count ... FILTER}). */
@Repository
@RequiredArgsConstructor
public class RelatoriosRepository {

    private final JdbcTemplate jdbc;

    /** Matrículas ativas de uma turma do ano (a réplica traz a capacidade). */
    public record OcupacaoTurma(Long turmaId, String codigo, String nome, String turno, Integer capacidade, long matriculados) {
    }

    public List<OcupacaoTurma> ocupacao(Integer anoLetivo) {
        return jdbc.query("""
                        SELECT t.id, t.codigo, t.nome, t.turno, t.capacidade,
                               count(m.id) FILTER (WHERE m.status = 'ATIVA') AS matriculados
                          FROM turma_replica t
                          LEFT JOIN matricula m ON m.turma_id = t.id
                         WHERE t.ano_letivo = ? AND NOT t.removida
                         GROUP BY t.id, t.codigo, t.nome, t.turno, t.capacidade
                         ORDER BY t.codigo
                        """,
                (rs, linha) -> new OcupacaoTurma(rs.getLong("id"), rs.getString("codigo"), rs.getString("nome"),
                        rs.getString("turno"), (Integer) rs.getObject("capacidade"), rs.getLong("matriculados")),
                anoLetivo);
    }

    /**
     * Totais da escola no ano letivo. A frequência média é o percentual de presença (presença ou
     * atraso) de todos os registros de chamada do ano; a média geral é a média simples de todas as
     * notas do ano, normalizadas para 0–10.
     */
    public record Totais(long alunos, long turmas, long matriculasAtivas, BigDecimal frequenciaMedia, BigDecimal mediaGeral) {
    }

    public Totais totais(Integer anoLetivo) {
        return jdbc.queryForObject("""
                        SELECT (SELECT count(*) FROM aluno) AS alunos,
                               (SELECT count(*) FROM turma_replica WHERE ano_letivo = ? AND NOT removida) AS turmas,
                               (SELECT count(*) FROM matricula WHERE ano_letivo = ? AND status = 'ATIVA') AS ativas,
                               (SELECT round(100.0 * count(*) FILTER (WHERE r.status IN ('PRESENTE', 'ATRASO'))
                                             / nullif(count(*), 0), 2)
                                  FROM registro_frequencia r
                                  JOIN chamada c ON c.id = r.chamada_id
                                  JOIN turma_replica t ON t.id = c.turma_id
                                 WHERE t.ano_letivo = ?) AS frequencia,
                               (SELECT round(avg(n.valor / a.nota_maxima * 10), 2)
                                  FROM nota n
                                  JOIN avaliacao a ON a.id = n.avaliacao_id
                                  JOIN turma_replica t ON t.id = a.turma_id
                                 WHERE t.ano_letivo = ?) AS media
                        """,
                (rs, linha) -> new Totais(rs.getLong("alunos"), rs.getLong("turmas"), rs.getLong("ativas"),
                        rs.getBigDecimal("frequencia"), rs.getBigDecimal("media")),
                anoLetivo, anoLetivo, anoLetivo, anoLetivo);
    }
}
