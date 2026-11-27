package com.distrischool.gestao_administrativa.horario;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Consultas da grade, sem ordem (o dia é guardado como texto; a ordem da semana é aplicada em
 * Java por {@link HorarioService}). As de conflito trazem só os horários de um dia (o mesmo do horário novo):
 * a regra de sobreposição em si fica em {@link RegrasHorario}, e o volume por dia é pequeno.
 */
public interface HorarioAulaRepository extends JpaRepository<HorarioAula, Long> {

    String COM_OFERTA = """
            select h from HorarioAula h
              join fetch h.turmaDisciplina td
              join fetch td.turma t
              join fetch td.disciplina d
              left join fetch td.professor p
            """;

    @Query(COM_OFERTA + " where t.id = :turmaId")
    List<HorarioAula> daTurma(@Param("turmaId") Long turmaId);

    @Query(COM_OFERTA + " where p.id = :professorId and t.anoLetivo = :anoLetivo")
    List<HorarioAula> doProfessor(@Param("professorId") Long professorId, @Param("anoLetivo") Integer anoLetivo);

    @Query(COM_OFERTA + " where t.id = :turmaId and h.diaSemana = :dia")
    List<HorarioAula> daTurmaNoDia(@Param("turmaId") Long turmaId, @Param("dia") DiaSemana dia);

    /** Mesmo ano letivo: a grade de 2025 não conflita com a de 2026. */
    @Query(COM_OFERTA + " where p.id = :professorId and t.anoLetivo = :anoLetivo and h.diaSemana = :dia")
    List<HorarioAula> doProfessorNoDia(@Param("professorId") Long professorId, @Param("anoLetivo") Integer anoLetivo,
                                       @Param("dia") DiaSemana dia);

    /** {@code sala} já normalizada por {@link RegrasHorario#normalizarSala}. */
    @Query(COM_OFERTA + " where lower(trim(h.sala)) = :sala and t.anoLetivo = :anoLetivo and h.diaSemana = :dia")
    List<HorarioAula> daSalaNoDia(@Param("sala") String sala, @Param("anoLetivo") Integer anoLetivo,
                                  @Param("dia") DiaSemana dia);

    @Query(COM_OFERTA + " where td.id = :ofertaId")
    List<HorarioAula> daOferta(@Param("ofertaId") Long ofertaId);

    @Query(COM_OFERTA + " where h.id = :id and t.id = :turmaId")
    Optional<HorarioAula> daTurmaPorId(@Param("turmaId") Long turmaId, @Param("id") Long id);
}
