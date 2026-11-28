package com.distrischool.gestao_administrativa.horario;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Turmas, disciplinas, aulas por semana e carga horária semanal (soma das durações das aulas) de um
 * professor no ano letivo. {@code cargaHorariaSemanal} vem como texto ("12h30") e em horas decimais.
 */
public record RelatorioProfessorResponse(
        Long professorId,
        String professorNome,
        Integer anoLetivo,
        int totalTurmas,
        long aulasPorSemana,
        long minutosPorSemana,
        BigDecimal horasPorSemana,
        String cargaHorariaSemanal,
        List<Oferta> ofertas
) {

    public record Oferta(Long turmaId, String turmaCodigo, String turmaNome, Long disciplinaId, String disciplinaCodigo,
                         String disciplinaNome, long aulasPorSemana, long minutosPorSemana, BigDecimal horasPorSemana,
                         String cargaHorariaSemanal) {

        static Oferta de(CargaHorariaRepository.CargaOferta carga) {
            return new Oferta(carga.turmaId(), carga.turmaCodigo(), carga.turmaNome(), carga.disciplinaId(),
                    carga.disciplinaCodigo(), carga.disciplinaNome(), carga.aulasPorSemana(), carga.minutosPorSemana(),
                    horas(carga.minutosPorSemana()), formatar(carga.minutosPorSemana()));
        }
    }

    public static RelatorioProfessorResponse de(Long professorId, String professorNome, Integer anoLetivo,
                                                List<CargaHorariaRepository.CargaOferta> cargas) {
        long aulas = cargas.stream().mapToLong(CargaHorariaRepository.CargaOferta::aulasPorSemana).sum();
        long minutos = cargas.stream().mapToLong(CargaHorariaRepository.CargaOferta::minutosPorSemana).sum();
        int turmas = (int) cargas.stream().map(CargaHorariaRepository.CargaOferta::turmaId).distinct().count();
        return new RelatorioProfessorResponse(professorId, professorNome, anoLetivo, turmas, aulas, minutos,
                horas(minutos), formatar(minutos), cargas.stream().map(Oferta::de).toList());
    }

    /** Minutos em horas, com 2 casas. */
    static BigDecimal horas(long minutos) {
        return BigDecimal.valueOf(minutos).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
    }

    /** 750 minutos -> "12h30"; 0 -> "0h00". */
    static String formatar(long minutos) {
        return (minutos / 60) + "h" + String.format("%02d", minutos % 60);
    }
}
