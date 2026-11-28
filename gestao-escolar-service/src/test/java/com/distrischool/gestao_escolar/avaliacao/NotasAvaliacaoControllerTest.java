package com.distrischool.gestao_escolar.avaliacao;

import com.distrischool.gestao_escolar.avaliacao.NotasAvaliacaoService.AlunoNota;
import com.distrischool.gestao_escolar.avaliacao.NotasAvaliacaoService.NotasAvaliacaoResponse;
import com.distrischool.gestao_escolar.avaliacao.NotasAvaliacaoService.SituacaoNota;
import com.distrischool.gestao_escolar.common.RecursoNaoEncontradoException;
import com.distrischool.gestao_escolar.common.RelogioConfig;
import com.distrischool.gestao_escolar.matricula.StatusMatricula;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(NotasAvaliacaoController.class)
@Import(RelogioConfig.class)
class NotasAvaliacaoControllerTest {

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private NotasAvaliacaoService service;

    private static NotasAvaliacaoResponse prova() {
        return new NotasAvaliacaoResponse(5L, "Prova 1", TipoAvaliacao.PROVA, LocalDate.of(2026, 3, 10), 1,
                BigDecimal.ONE, new BigDecimal("10.00"), 1L, "9A", "9º Ano A", 3L, "MAT", "Matemática",
                2, 1, 1, new BigDecimal("8.50"), new BigDecimal("8.50"), new BigDecimal("8.50"),
                List.of(new AlunoNota(11L, 101L, "2026000001", "Ana", StatusMatricula.ATIVA, 40L, new BigDecimal("8.50"), SituacaoNota.LANCADA),
                        new AlunoNota(12L, 102L, "2026000002", "Bruno", StatusMatricula.ATIVA, null, null, SituacaoNota.PENDENTE)));
    }

    @Test
    void jsonTrazOsAlunosAsSituacoesEOResumo() throws Exception {
        when(service.gerar(5L)).thenReturn(prova());

        mockMvc.perform(get("/api/avaliacoes/5/notas/relatorio"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notaMaxima").value(10.0))
                .andExpect(jsonPath("$.media").value(8.5))
                .andExpect(jsonPath("$.lancadas").value(1))
                .andExpect(jsonPath("$.pendentes").value(1))
                .andExpect(jsonPath("$.alunos[0].situacao").value("LANCADA"))
                .andExpect(jsonPath("$.alunos[0].notaId").value(40))
                .andExpect(jsonPath("$.alunos[1].situacao").value("PENDENTE"))
                .andExpect(jsonPath("$.alunos[1].nota").doesNotExist());
    }

    @Test
    void csvTemSoAsColunasNecessarias() throws Exception {
        when(service.gerar(5L)).thenReturn(prova());

        byte[] csv = mockMvc.perform(get("/api/avaliacoes/5/notas/relatorio").param("formato", "csv"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition", startsWith("attachment; filename=\"notas-avaliacao-5-")))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(csv, StandardCharsets.UTF_8)).contains(
                "Aluno;Matrícula;Nota;Nota máxima;Situação\r\n",
                "Ana;2026000001;8,50;10,00;Lançada\r\n",
                "Bruno;2026000002;;10,00;Pendente\r\n");
    }

    @Test
    void pdfTrazAsNotasEOResumo() throws Exception {
        when(service.gerar(5L)).thenReturn(prova());

        byte[] pdf = mockMvc.perform(get("/api/avaliacoes/5/notas/relatorio").param("formato", "pdf"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andReturn().getResponse().getContentAsByteArray();
        PdfReader leitor = new PdfReader(pdf);
        assertThat(new PdfTextExtractor(leitor).getTextFromPage(1))
                .contains("Notas da avaliação", "Prova 1", "Ana", "8,50", "Pendente", "Lançadas: 1 de 2", "média 8,50");
        leitor.close();
    }

    @Test
    void formatoDesconhecidoE404() throws Exception {
        mockMvc.perform(get("/api/avaliacoes/5/notas/relatorio").param("formato", "xlsx"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erros.formato").exists());
        when(service.gerar(99L)).thenThrow(new RecursoNaoEncontradoException("Avaliação", 99L));
        mockMvc.perform(get("/api/avaliacoes/99/notas/relatorio")).andExpect(status().isNotFound());
    }
}
