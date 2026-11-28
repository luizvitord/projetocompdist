package com.distrischool.gestao_administrativa.horario;

import com.distrischool.gestao_administrativa.common.RecursoNaoEncontradoException;
import com.distrischool.gestao_administrativa.common.RegraNegocioException;
import com.distrischool.gestao_administrativa.common.RelogioConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;

import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(HorarioController.class)
@Import(RelogioConfig.class)
class HorarioControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private HorarioService horarioService;

    @MockitoBean
    private RelatorioProfessorService relatorioService;

    private static HorarioResponse horario() {
        return new HorarioResponse(40L, 12L, "1A", "Turma 1A", 3L, "MAT", "Matemática", 7L, "João Prado",
                DiaSemana.SEGUNDA, LocalTime.of(7, 0), LocalTime.of(7, 50), "Sala 2");
    }

    private static final String CORPO = """
            {"disciplinaId": 3, "diaSemana": "SEGUNDA", "horaInicio": "07:00", "horaFim": "07:50", "sala": "Sala 2"}
            """;

    @Test
    void criaHorarioCom201ELocationEHorasNoFormatoHHmm() throws Exception {
        when(horarioService.criar(eq(12L), any())).thenReturn(horario());

        mockMvc.perform(post("/api/turmas/12/horarios").contentType(MediaType.APPLICATION_JSON).content(CORPO))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/turmas/12/horarios/40")))
                .andExpect(jsonPath("$.horaInicio").value("07:00"))
                .andExpect(jsonPath("$.horaFim").value("07:50"))
                .andExpect(jsonPath("$.professorNome").value("João Prado"));
    }

    @Test
    void conflitoE409ComAMensagem() throws Exception {
        when(horarioService.criar(eq(12L), any())).thenThrow(new RegraNegocioException(
                "O professor João Prado já tem aula de Matemática na turma 1A na segunda, 07:00–08:00"));

        mockMvc.perform(post("/api/turmas/12/horarios").contentType(MediaType.APPLICATION_JSON).content(CORPO))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("O professor João Prado já tem aula de Matemática na turma 1A na segunda, 07:00–08:00"));
    }

    @Test
    void fimAntesDoInicioEDiaInvalidoSao400() throws Exception {
        mockMvc.perform(post("/api/turmas/12/horarios").contentType(MediaType.APPLICATION_JSON).content("""
                        {"disciplinaId": 3, "diaSemana": "SEGUNDA", "horaInicio": "08:00", "horaFim": "08:00"}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erros.intervaloValido").value("a hora de fim deve ser depois da hora de início"));
        mockMvc.perform(post("/api/turmas/12/horarios").contentType(MediaType.APPLICATION_JSON).content("""
                        {"diaSemana": "SEGUNDA", "horaInicio": "07:00", "horaFim": "08:00", "sala": "%s"}
                        """.formatted("x".repeat(31))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erros.disciplinaId").exists())
                .andExpect(jsonPath("$.erros.sala").exists());
        verify(horarioService, never()).criar(any(), any());
    }

    @Test
    void gradeDaTurmaEAgendaDoProfessor() throws Exception {
        when(horarioService.daTurma(12L)).thenReturn(List.of(horario()));
        when(horarioService.doProfessor(7L, null)).thenReturn(List.of(horario()));

        mockMvc.perform(get("/api/turmas/12/horarios"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].diaSemana").value("SEGUNDA"))
                .andExpect(jsonPath("$[0].sala").value("Sala 2"));
        mockMvc.perform(get("/api/professores/7/horarios"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].turmaCodigo").value("1A"));
    }

    @Test
    void turmaInexistenteE404() throws Exception {
        when(horarioService.daTurma(99L)).thenThrow(new RecursoNaoEncontradoException("Turma", 99L));

        mockMvc.perform(get("/api/turmas/99/horarios")).andExpect(status().isNotFound());
    }

    private static RelatorioProfessorResponse relatorio() {
        return RelatorioProfessorResponse.de(7L, "João Prado", 2026, List.of(
                new CargaHorariaRepository.CargaOferta(7L, 12L, "1A", "Turma 1A", 3L, "MAT", "Matemática", 3, 150)));
    }

    @Test
    void relatorioEmJsonPorPadrao() throws Exception {
        when(relatorioService.gerar(7L, null)).thenReturn(relatorio());

        mockMvc.perform(get("/api/professores/7/relatorio"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cargaHorariaSemanal").value("2h30"))
                .andExpect(jsonPath("$.horasPorSemana").value(2.5))
                .andExpect(jsonPath("$.ofertas[0].aulasPorSemana").value(3));
    }

    @Test
    void relatorioEmCsvEPdfComoAnexo() throws Exception {
        when(relatorioService.gerar(eq(7L), isNull())).thenReturn(relatorio());
        when(relatorioService.csv(any())).thenReturn("csv".getBytes());
        when(relatorioService.pdf(any())).thenReturn("%PDF".getBytes());

        mockMvc.perform(get("/api/professores/7/relatorio").param("formato", "csv"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition",
                        matchesPattern("attachment; filename=\"carga-horaria-professor-7-\\d{8}\\.csv\".*")))
                .andExpect(header().string("Cache-Control", "no-store"));
        mockMvc.perform(get("/api/professores/7/relatorio").param("formato", "PDF"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition", matchesPattern(".*\\.pdf\".*")));
    }

    @Test
    void formatoDesconhecidoE400() throws Exception {
        mockMvc.perform(get("/api/professores/7/relatorio").param("formato", "xlsx"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erros.formato").value("deve ser json, csv ou pdf"));
        verify(relatorioService, never()).gerar(any(), any());
    }

    @Test
    void horasPorSemanaComDuasCasas() {
        org.assertj.core.api.Assertions.assertThat(RelatorioProfessorResponse.horas(200)).isEqualByComparingTo(new BigDecimal("3.33"));
        org.assertj.core.api.Assertions.assertThat(RelatorioProfessorResponse.formatar(750)).isEqualTo("12h30");
        org.assertj.core.api.Assertions.assertThat(RelatorioProfessorResponse.formatar(0)).isEqualTo("0h00");
    }
}
