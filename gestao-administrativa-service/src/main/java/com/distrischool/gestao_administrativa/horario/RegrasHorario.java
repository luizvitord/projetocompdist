package com.distrischool.gestao_administrativa.horario;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Regra de sobreposição da grade, sem dependência de banco (testada isoladamente).
 * <p>
 * Dois horários se sobrepõem quando são no mesmo dia e {@code inicioA < fimB && fimA > inicioB}.
 * Encostar (uma aula termina às 08:00 e a outra começa às 08:00) não é conflito.
 */
public final class RegrasHorario {

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private RegrasHorario() {
    }

    /** Um intervalo de aula: dia e horas de início e fim (fim depois do início). */
    public record Intervalo(DiaSemana dia, LocalTime inicio, LocalTime fim) {

        public static Intervalo de(HorarioAula horario) {
            return new Intervalo(horario.getDiaSemana(), horario.getHoraInicio(), horario.getHoraFim());
        }
    }

    public static boolean sobrepoe(Intervalo a, Intervalo b) {
        return a.dia() == b.dia() && a.inicio().isBefore(b.fim()) && a.fim().isAfter(b.inicio());
    }

    /** Sala como é comparada: sem espaços nas pontas e em minúsculas; vazia = sem sala. */
    public static String normalizarSala(String sala) {
        if (sala == null || sala.isBlank()) {
            return null;
        }
        return sala.trim().toLowerCase(Locale.ROOT);
    }

    /** "segunda, 07:00–08:00" */
    public static String descrever(Intervalo intervalo) {
        return intervalo.dia().rotulo() + ", " + HORA.format(intervalo.inicio()) + "–" + HORA.format(intervalo.fim());
    }

    /** Duração em minutos. */
    public static long minutos(Intervalo intervalo) {
        return java.time.Duration.between(intervalo.inicio(), intervalo.fim()).toMinutes();
    }
}
