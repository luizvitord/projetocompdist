package com.distrischool.gestao_administrativa.horario;

import com.distrischool.gestao_administrativa.common.RegraNegocioException;
import com.distrischool.gestao_administrativa.disciplina.Disciplina;
import com.distrischool.gestao_administrativa.horario.RegrasHorario.Intervalo;
import com.distrischool.gestao_administrativa.professor.Professor;
import com.distrischool.gestao_administrativa.turma.Turma;
import com.distrischool.gestao_administrativa.turma.TurmaDisciplina;
import com.distrischool.gestao_administrativa.turma.Turno;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Mensagens e casos de conflito sem banco: o repositório devolve os horários do dia. */
class VerificadorConflitosTest {

    private HorarioAulaRepository repository;
    private VerificadorConflitos verificador;

    private Professor joao;
    private Professor marina;
    private TurmaDisciplina matematica1A;
    private TurmaDisciplina fisica1B;
    private TurmaDisciplina historia1A;

    @BeforeEach
    void preparar() {
        repository = mock(HorarioAulaRepository.class);
        verificador = new VerificadorConflitos(repository);
        joao = professor(7L, "João");
        marina = professor(8L, "Marina");
        Turma turma1A = turma(1L, "1A");
        Turma turma1B = turma(2L, "1B");
        matematica1A = oferta(10L, turma1A, disciplina(3L, "Matemática"), joao);
        fisica1B = oferta(11L, turma1B, disciplina(4L, "Física"), marina);
        historia1A = oferta(12L, turma1A, disciplina(5L, "História"), null);
    }

    @Test
    void mesmaTurmaNoMesmoHorarioDizComQuemConflita() {
        when(repository.daTurmaNoDia(1L, DiaSemana.SEGUNDA))
                .thenReturn(List.of(horario(100L, matematica1A, "07:00", "08:00", null)));

        assertThatThrownBy(() -> verificador.verificar(historia1A, segunda("07:30", "08:30"), null, null))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessage("A turma 1A já tem aula de Matemática na segunda, 07:00–08:00");
    }

    @Test
    void professorComAulaEmOutraTurma() {
        when(repository.doProfessorNoDia(8L, 2026, DiaSemana.SEGUNDA))
                .thenReturn(List.of(horario(101L, fisica1B, "07:00", "08:00", null)));
        TurmaDisciplina quimica1A = oferta(13L, matematica1A.getTurma(), disciplina(6L, "Química"), marina);

        assertThatThrownBy(() -> verificador.verificar(quimica1A, segunda("07:00", "07:50"), null, null))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessage("O professor Marina já tem aula de Física na turma 1B na segunda, 07:00–08:00");
        verify(repository).doProfessorNoDia(8L, 2026, DiaSemana.SEGUNDA);
    }

    @Test
    void salaOcupadaPorOutraTurma() {
        when(repository.daSalaNoDia("lab 1", 2026, DiaSemana.SEGUNDA))
                .thenReturn(List.of(horario(102L, fisica1B, "07:00", "08:00", "Lab 1")));

        assertThatThrownBy(() -> verificador.verificar(historia1A, segunda("07:30", "08:00"), "  LAB 1 ", null))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessage("A sala Lab 1 já está ocupada por Física na turma 1B na segunda, 07:00–08:00");
    }

    @Test
    void aulaEncostadaNaoConflita() {
        when(repository.daTurmaNoDia(1L, DiaSemana.SEGUNDA))
                .thenReturn(List.of(horario(100L, matematica1A, "07:00", "08:00", "Sala 2")));
        when(repository.doProfessorNoDia(7L, 2026, DiaSemana.SEGUNDA))
                .thenReturn(List.of(horario(100L, matematica1A, "07:00", "08:00", "Sala 2")));
        when(repository.daSalaNoDia("sala 2", 2026, DiaSemana.SEGUNDA))
                .thenReturn(List.of(horario(100L, matematica1A, "07:00", "08:00", "Sala 2")));

        assertThatCode(() -> verificador.verificar(matematica1A, segunda("08:00", "09:00"), "Sala 2", null))
                .doesNotThrowAnyException();
    }

    @Test
    void editarUmHorarioNaoConflitaComEleMesmo() {
        HorarioAula atual = horario(100L, matematica1A, "07:00", "08:00", null);
        when(repository.daTurmaNoDia(1L, DiaSemana.SEGUNDA)).thenReturn(List.of(atual));
        when(repository.doProfessorNoDia(7L, 2026, DiaSemana.SEGUNDA)).thenReturn(List.of(atual));

        assertThatCode(() -> verificador.verificar(matematica1A, segunda("07:10", "08:10"), null, 100L))
                .doesNotThrowAnyException();
    }

    @Test
    void ofertaSemProfessorESemSalaSoConfereATurma() {
        verificador.verificar(historia1A, segunda("07:00", "08:00"), null, null);

        verify(repository).daTurmaNoDia(1L, DiaSemana.SEGUNDA);
        verify(repository, never()).doProfessorNoDia(anyLong(), any(), any());
        verify(repository, never()).daSalaNoDia(anyString(), any(), any());
    }

    @Test
    void trocaDeProfessorConfereCadaHorarioDaOfertaNaGradeDoNovoProfessor() {
        when(repository.daOferta(10L)).thenReturn(List.of(
                horario(100L, matematica1A, "09:00", "10:00", null),
                horario(103L, matematica1A, "07:00", "08:00", null)));
        when(repository.doProfessorNoDia(eq(8L), eq(2026), eq(DiaSemana.SEGUNDA)))
                .thenReturn(List.of(horario(101L, fisica1B, "07:30", "08:30", null)));

        assertThatThrownBy(() -> verificador.verificarTrocaDeProfessor(matematica1A, marina))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessage("O professor Marina já tem aula de Física na turma 1B na segunda, 07:30–08:30");
    }

    @Test
    void trocaDeProfessorIgnoraOsHorariosDaPropriaOferta() {
        HorarioAula daOferta = horario(100L, matematica1A, "07:00", "08:00", null);
        when(repository.daOferta(10L)).thenReturn(List.of(daOferta));
        // Ex.: o professor novo já constava na oferta (repetição) ou a consulta trouxe a própria aula
        when(repository.doProfessorNoDia(eq(8L), eq(2026), eq(DiaSemana.SEGUNDA))).thenReturn(List.of(daOferta));

        assertThatCode(() -> verificador.verificarTrocaDeProfessor(matematica1A, marina)).doesNotThrowAnyException();
    }

    // --- dados ---

    private static Intervalo segunda(String inicio, String fim) {
        return new Intervalo(DiaSemana.SEGUNDA, LocalTime.parse(inicio), LocalTime.parse(fim));
    }

    private static HorarioAula horario(Long id, TurmaDisciplina oferta, String inicio, String fim, String sala) {
        HorarioAula horario = new HorarioAula();
        horario.setId(id);
        horario.setTurmaDisciplina(oferta);
        horario.setDiaSemana(DiaSemana.SEGUNDA);
        horario.setHoraInicio(LocalTime.parse(inicio));
        horario.setHoraFim(LocalTime.parse(fim));
        horario.setSala(sala);
        return horario;
    }

    private static Turma turma(Long id, String codigo) {
        Turma turma = new Turma();
        turma.setId(id);
        turma.setCodigo(codigo);
        turma.setNome("Turma " + codigo);
        turma.setAnoLetivo(2026);
        turma.setTurno(Turno.MANHA);
        return turma;
    }

    private static Disciplina disciplina(Long id, String nome) {
        Disciplina disciplina = new Disciplina();
        disciplina.setId(id);
        disciplina.setCodigo(nome.substring(0, 3).toUpperCase());
        disciplina.setNome(nome);
        return disciplina;
    }

    private static Professor professor(Long id, String nome) {
        Professor professor = new Professor();
        professor.setId(id);
        professor.setNome(nome);
        return professor;
    }

    private static TurmaDisciplina oferta(Long id, Turma turma, Disciplina disciplina, Professor professor) {
        TurmaDisciplina oferta = new TurmaDisciplina();
        oferta.setId(id);
        oferta.setTurma(turma);
        oferta.setDisciplina(disciplina);
        oferta.setProfessor(professor);
        return oferta;
    }
}
