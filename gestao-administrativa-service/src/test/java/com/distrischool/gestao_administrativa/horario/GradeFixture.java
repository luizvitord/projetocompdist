package com.distrischool.gestao_administrativa.horario;

import com.distrischool.gestao_administrativa.disciplina.Disciplina;
import com.distrischool.gestao_administrativa.disciplina.DisciplinaRepository;
import com.distrischool.gestao_administrativa.professor.Professor;
import com.distrischool.gestao_administrativa.professor.ProfessorRepository;
import com.distrischool.gestao_administrativa.turma.Turma;
import com.distrischool.gestao_administrativa.turma.TurmaDisciplina;
import com.distrischool.gestao_administrativa.turma.TurmaRepository;
import com.distrischool.gestao_administrativa.turma.Turno;

import java.time.LocalTime;

/** Cadastros mínimos para os testes da grade com PostgreSQL real. */
record GradeFixture(ProfessorRepository professores, DisciplinaRepository disciplinas, TurmaRepository turmas) {

    Professor professor(String nome) {
        Professor professor = new Professor();
        professor.setNome(nome);
        professor.setQualificacao("Licenciatura");
        professor.setEmail(nome.toLowerCase().replace(' ', '.') + "@escola.test");
        professor.setTelefone("11999990000");
        return professores.save(professor);
    }

    Disciplina disciplina(String codigo, String nome) {
        Disciplina disciplina = new Disciplina();
        disciplina.setCodigo(codigo);
        disciplina.setNome(nome);
        return disciplinas.save(disciplina);
    }

    Turma turma(String codigo, int anoLetivo) {
        Turma turma = new Turma();
        turma.setCodigo(codigo);
        turma.setNome("Turma " + codigo);
        turma.setAnoLetivo(anoLetivo);
        turma.setTurno(Turno.MANHA);
        turma.setCapacidade(30);
        return turmas.save(turma);
    }

    /** Oferta da disciplina na turma (cascata pela turma). */
    TurmaDisciplina ofertar(Turma turma, Disciplina disciplina, Professor professor) {
        TurmaDisciplina oferta = new TurmaDisciplina();
        oferta.setTurma(turma);
        oferta.setDisciplina(disciplina);
        oferta.setProfessor(professor);
        turma.getDisciplinas().add(oferta);
        if (professor != null) {
            turma.getProfessores().add(professor);
        }
        turmas.saveAndFlush(turma);
        return oferta;
    }

    static HorarioRequest aula(Disciplina disciplina, DiaSemana dia, String inicio, String fim, String sala) {
        return new HorarioRequest(disciplina.getId(), dia, LocalTime.parse(inicio), LocalTime.parse(fim), sala);
    }
}
