package com.distrischool.gestao_administrativa.calendario;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

/** Eventos que cruzam o período [inicio, fim] (um evento de vários dias aparece em todos eles). */
public interface EventoCalendarioRepository extends JpaRepository<EventoCalendario, Long> {

    @Query("""
            select e from EventoCalendario e left join fetch e.turma
             where e.dataInicio <= :fim and e.dataFim >= :inicio
             order by e.dataInicio, e.id
            """)
    List<EventoCalendario> doPeriodo(@Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim);

    /** Os da turma e os da escola inteira (sem turma). */
    @Query("""
            select e from EventoCalendario e left join fetch e.turma t
             where e.dataInicio <= :fim and e.dataFim >= :inicio and (t is null or t.id = :turmaId)
             order by e.dataInicio, e.id
            """)
    List<EventoCalendario> doPeriodoDaTurma(@Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim,
                                           @Param("turmaId") Long turmaId);
}
