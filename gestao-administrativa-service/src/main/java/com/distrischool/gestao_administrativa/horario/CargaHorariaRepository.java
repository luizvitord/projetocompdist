package com.distrischool.gestao_administrativa.horario;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Carga horária semanal agregada no banco ({@code GROUP BY} por oferta): aulas por semana e soma
 * das durações. As ofertas sem horário aparecem com zero.
 */
@Repository
@RequiredArgsConstructor
public class CargaHorariaRepository {

    private final JdbcTemplate jdbc;

    /** Uma oferta (turma + disciplina) do professor no ano letivo. */
    public record CargaOferta(Long professorId, Long turmaId, String turmaCodigo, String turmaNome, Long disciplinaId,
                              String disciplinaCodigo, String disciplinaNome, long aulasPorSemana, long minutosPorSemana) {
    }

    private static final String CONSULTA = """
            SELECT td.professor_id, t.id AS turma_id, t.codigo AS turma_codigo, t.nome AS turma_nome,
                   d.id AS disciplina_id, d.codigo AS disciplina_codigo, d.nome AS disciplina_nome,
                   count(h.id) AS aulas,
                   coalesce(sum(extract(epoch FROM (h.hora_fim - h.hora_inicio)) / 60), 0)::bigint AS minutos
              FROM turma_disciplina td
              JOIN turma t ON t.id = td.turma_id
              JOIN disciplina d ON d.id = td.disciplina_id
              LEFT JOIN horario_aula h ON h.turma_disciplina_id = td.id
             WHERE t.ano_letivo = ? AND td.professor_id = ?
             GROUP BY td.professor_id, t.id, t.codigo, t.nome, d.id, d.codigo, d.nome
             ORDER BY td.professor_id, t.codigo, d.codigo
            """;

    public List<CargaOferta> doProfessor(Long professorId, Integer anoLetivo) {
        return jdbc.query(CONSULTA, (rs, linha) -> mapear(rs), anoLetivo, professorId);
    }

    /** Um professor no ano letivo: turmas, ofertas, aulas por semana e minutos (zero sem grade). */
    public record CargaProfessor(Long professorId, String professorNome, long turmas, long disciplinas,
                                 long aulasPorSemana, long minutosPorSemana) {
    }

    /**
     * Todos os professores, inclusive os sem aula no ano (zero), agregados no banco por professor.
     * A oferta entra pelo ano letivo da turma; os horários, pela oferta.
     */
    public List<CargaProfessor> porProfessor(Integer anoLetivo) {
        return jdbc.query("""
                        SELECT p.id, p.nome,
                               count(DISTINCT td.turma_id) AS turmas,
                               count(DISTINCT td.id) AS ofertas,
                               count(h.id) AS aulas,
                               coalesce(sum(extract(epoch FROM (h.hora_fim - h.hora_inicio)) / 60), 0)::bigint AS minutos
                          FROM professor p
                          LEFT JOIN (turma_disciplina td JOIN turma t ON t.id = td.turma_id AND t.ano_letivo = ?)
                                 ON td.professor_id = p.id
                          LEFT JOIN horario_aula h ON h.turma_disciplina_id = td.id
                         GROUP BY p.id, p.nome
                         ORDER BY p.nome, p.id
                        """,
                (rs, linha) -> new CargaProfessor(rs.getLong("id"), rs.getString("nome"), rs.getLong("turmas"),
                        rs.getLong("ofertas"), rs.getLong("aulas"), rs.getLong("minutos")),
                anoLetivo);
    }

    private static CargaOferta mapear(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new CargaOferta(rs.getLong("professor_id"), rs.getLong("turma_id"), rs.getString("turma_codigo"),
                rs.getString("turma_nome"), rs.getLong("disciplina_id"), rs.getString("disciplina_codigo"),
                rs.getString("disciplina_nome"), rs.getLong("aulas"), rs.getLong("minutos"));
    }
}
