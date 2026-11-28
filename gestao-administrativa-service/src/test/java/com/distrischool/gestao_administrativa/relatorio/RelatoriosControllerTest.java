package com.distrischool.gestao_administrativa.relatorio;

import com.distrischool.gestao_administrativa.common.RelogioConfig;
import com.distrischool.gestao_administrativa.disciplina.DisciplinaRepository;
import com.distrischool.gestao_administrativa.horario.CargaHorariaRepository;
import com.distrischool.gestao_administrativa.horario.CargaHorariaRepository.CargaProfessor;
import com.distrischool.gestao_administrativa.professor.ProfessorRepository;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Year;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RelatoriosController.class)
@Import(RelogioConfig.class)
class RelatoriosControllerTest {

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private CargaHorariaRepository cargaHorariaRepository;
    @MockitoBean
    private ProfessorRepository professorRepository;
    @MockitoBean
    private DisciplinaRepository disciplinaRepository;

    private void cargas() {
        when(cargaHorariaRepository.porProfessor(anyInt())).thenReturn(List.of(
                new CargaProfessor(7L, "João Prado", 2, 2, 3, 150),
                new CargaProfessor(8L, "Marina Reis", 0, 0, 0, 0)));
    }

    @Test
    void cargaHorariaEmJsonComOAnoCorrentePorPadrao() throws Exception {
        cargas();

        mockMvc.perform(get("/api/relatorios/carga-horaria"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.anoLetivo").value(Year.now(RelogioConfig.FUSO_ESCOLA).getValue()))
                .andExpect(jsonPath("$.totalAulasPorSemana").value(3))
                .andExpect(jsonPath("$.professores[0].cargaHorariaSemanal").value("2h30"))
                .andExpect(jsonPath("$.professores[1].horasPorSemana").value(0));
    }

    @Test
    void cargaHorariaEmCsvEPdf() throws Exception {
        cargas();

        byte[] csv = mockMvc.perform(get("/api/relatorios/carga-horaria").param("anoLetivo", "2026").param("formato", "csv"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition", matchesPattern("attachment; filename=\"carga-horaria-2026-\\d{8}\\.csv\".*")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(csv, StandardCharsets.UTF_8))
                .isEqualTo("\uFEFFProfessor;Turmas;Disciplinas;Aulas por semana;Carga horária semanal (h)\r\n"
                        + "João Prado;2;2;3;2,50\r\nMarina Reis;0;0;0;0,00\r\n");

        byte[] pdf = mockMvc.perform(get("/api/relatorios/carga-horaria").param("anoLetivo", "2026").param("formato", "pdf"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andReturn().getResponse().getContentAsByteArray();
        PdfReader leitor = new PdfReader(pdf);
        assertThat(new PdfTextExtractor(leitor).getTextFromPage(1)).contains("Carga horária dos professores", "Ano letivo: 2026",
                "João Prado", "2h30", "Marina Reis", "0h00");
        leitor.close();
    }

    @Test
    void totaisDeProfessoresEDisciplinasAtivas() throws Exception {
        when(professorRepository.count()).thenReturn(12L);
        when(disciplinaRepository.countByAtivaTrue()).thenReturn(9L);

        mockMvc.perform(get("/api/relatorios/totais"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.professores").value(12))
                .andExpect(jsonPath("$.disciplinas").value(9));
    }
}
