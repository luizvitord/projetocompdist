package com.distrischool.gestao_administrativa.horario;

import com.distrischool.gestao_administrativa.horario.RegrasHorario.Intervalo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

class RegrasHorarioTest {

    private static Intervalo intervalo(DiaSemana dia, String inicio, String fim) {
        return new Intervalo(dia, LocalTime.parse(inicio), LocalTime.parse(fim));
    }

    @ParameterizedTest(name = "07:00-08:00 x {0}-{1} -> {2}")
    @CsvSource({
            // Encostar não é conflito, nos dois sentidos
            "08:00, 09:00, false",
            "06:00, 07:00, false",
            // Sobreposição parcial, contido, contendo e igual
            "07:30, 08:30, true",
            "06:30, 07:10, true",
            "07:10, 07:50, true",
            "06:00, 09:00, true",
            "07:00, 08:00, true",
            // Longe
            "10:00, 11:00, false"
    })
    void sobreposicaoNoMesmoDia(String inicio, String fim, boolean esperado) {
        Intervalo aula = intervalo(DiaSemana.SEGUNDA, "07:00", "08:00");
        Intervalo outra = intervalo(DiaSemana.SEGUNDA, inicio, fim);

        assertThat(RegrasHorario.sobrepoe(aula, outra)).isEqualTo(esperado);
        // A regra é simétrica
        assertThat(RegrasHorario.sobrepoe(outra, aula)).isEqualTo(esperado);
    }

    @Test
    void diasDiferentesNuncaConflitam() {
        assertThat(RegrasHorario.sobrepoe(intervalo(DiaSemana.SEGUNDA, "07:00", "08:00"),
                intervalo(DiaSemana.TERCA, "07:00", "08:00"))).isFalse();
    }

    @Test
    void salaComparadaSemMaiusculasNemEspacosNasPontas() {
        assertThat(RegrasHorario.normalizarSala("  Lab 1 ")).isEqualTo("lab 1");
        assertThat(RegrasHorario.normalizarSala("LAB 1")).isEqualTo("lab 1");
        assertThat(RegrasHorario.normalizarSala("   ")).isNull();
        assertThat(RegrasHorario.normalizarSala(null)).isNull();
    }

    @Test
    void descricaoEDuracao() {
        Intervalo aula = intervalo(DiaSemana.TERCA, "07:00", "08:40");

        assertThat(RegrasHorario.descrever(aula)).isEqualTo("terça, 07:00–08:40");
        assertThat(RegrasHorario.minutos(aula)).isEqualTo(100);
    }
}
