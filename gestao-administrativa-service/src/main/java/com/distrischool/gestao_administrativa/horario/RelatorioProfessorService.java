package com.distrischool.gestao_administrativa.horario;

import com.distrischool.gestao_administrativa.professor.Professor;
import com.distrischool.gestao_administrativa.professor.ProfessorService;
import com.distrischool.gestao_administrativa.relatorio.CsvWriter;
import com.distrischool.gestao_administrativa.relatorio.PdfTabela;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Relatório de carga horária de um professor (JSON, CSV e PDF). Só os dados da grade: nome do
 * professor, turmas, disciplinas e horas; nenhum contato.
 */
@Service
@RequiredArgsConstructor
public class RelatorioProfessorService {

    private static final DateTimeFormatter GERADO_EM = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    static final List<String> COLUNAS = List.of("Turma", "Nome da turma", "Disciplina", "Aulas por semana",
            "Carga horária semanal (h)");

    private final ProfessorService professorService;
    private final CargaHorariaRepository cargaHorariaRepository;
    private final Clock clock;

    @Transactional(readOnly = true)
    public RelatorioProfessorResponse gerar(Long professorId, Integer anoLetivo) {
        Professor professor = professorService.obter(professorId);
        Integer ano = anoLetivo != null ? anoLetivo : Year.now(clock).getValue();
        return RelatorioProfessorResponse.de(professor.getId(), professor.getNome(), ano,
                cargaHorariaRepository.doProfessor(professorId, ano));
    }

    public byte[] csv(RelatorioProfessorResponse relatorio) {
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        try (CsvWriter csv = new CsvWriter(saida)) {
            csv.linha(COLUNAS);
            for (RelatorioProfessorResponse.Oferta oferta : relatorio.ofertas()) {
                csv.linha(oferta.turmaCodigo(), oferta.turmaNome(), oferta.disciplinaNome(), oferta.aulasPorSemana(),
                        oferta.horasPorSemana());
            }
            csv.linha("Total", null, null, relatorio.aulasPorSemana(), relatorio.horasPorSemana());
        }
        return saida.toByteArray();
    }

    public byte[] pdf(RelatorioProfessorResponse relatorio) {
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        try (PdfTabela pdf = new PdfTabela(saida, "DistriSchool – Carga horária do professor", List.of(
                "Professor: " + relatorio.professorNome(),
                "Ano letivo: " + relatorio.anoLetivo(),
                "Gerado em " + GERADO_EM.format(LocalDateTime.now(clock))),
                COLUNAS, new float[]{2, 4, 4, 2, 2}, false)) {
            for (RelatorioProfessorResponse.Oferta oferta : relatorio.ofertas()) {
                pdf.linha(oferta.turmaCodigo(), oferta.turmaNome(), oferta.disciplinaNome(),
                        String.valueOf(oferta.aulasPorSemana()), oferta.cargaHorariaSemanal());
            }
            pdf.rodape(List.of(
                    "Turmas: " + relatorio.totalTurmas() + "   Aulas por semana: " + relatorio.aulasPorSemana(),
                    "Carga horária semanal: " + relatorio.cargaHorariaSemanal()));
        }
        return saida.toByteArray();
    }
}
