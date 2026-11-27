package com.distrischool.gestao_escolar.relatorio;

import com.distrischool.gestao_escolar.avaliacao.RelatorioDesempenhoService;
import com.distrischool.gestao_escolar.avaliacao.RelatorioDesempenhoService.DesempenhoDisciplina;
import com.distrischool.gestao_escolar.avaliacao.RelatorioDesempenhoService.DesempenhoResponse;
import com.distrischool.gestao_escolar.common.RelogioConfig;
import com.distrischool.gestao_escolar.turma.AdministrativaClient;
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
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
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
    private RelatorioDesempenhoService desempenhoService;
    @MockitoBean
    private RelatoriosRepository repository;
    @MockitoBean
    private AdministrativaClient administrativaClient;

    @Test
    void visaoGeralComOsTotaisDaAdministrativa() throws Exception {
        when(repository.totais(2026)).thenReturn(new RelatoriosRepository.Totais(120, 5, 110, new BigDecimal("91.50"), new BigDecimal("7.25")));
        when(administrativaClient.buscarTotais()).thenReturn(Optional.of(new AdministrativaClient.TotaisAdministrativos(12L, 9L)));

        mockMvc.perform(get("/api/relatorios/visao-geral").param("anoLetivo", "2026"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alunos").value(120))
                .andExpect(jsonPath("$.professores").value(12))
                .andExpect(jsonPath("$.disciplinas").value(9))
                .andExpect(jsonPath("$.frequenciaMedia").value(91.5))
                .andExpect(jsonPath("$.mediaGeral").value(7.25))
                .andExpect(jsonPath("$.dadosAdministrativosDisponiveis").value(true));
    }

    @Test
    void visaoGeralSaiSemProfessoresEDisciplinasComAAdministrativaForaDoAr() throws Exception {
        when(repository.totais(2026)).thenReturn(new RelatoriosRepository.Totais(120, 5, 110, null, null));
        when(administrativaClient.buscarTotais()).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/relatorios/visao-geral").param("anoLetivo", "2026"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.professores").doesNotExist())
                .andExpect(jsonPath("$.dadosAdministrativosDisponiveis").value(false));
        byte[] csv = mockMvc.perform(get("/api/relatorios/visao-geral").param("anoLetivo", "2026").param("formato", "csv"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", startsWith("attachment; filename=\"visao-geral-2026-")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(csv, StandardCharsets.UTF_8)).contains("Indicador;Valor", "Alunos cadastrados;120", "Professores;\r\n");
    }

    @Test
    void ocupacaoCalculaVagasEPercentual() throws Exception {
        when(repository.ocupacao(2026)).thenReturn(List.of(
                new RelatoriosRepository.OcupacaoTurma(1L, "9A", "9º Ano A", "MANHA", 30, 27),
                new RelatoriosRepository.OcupacaoTurma(2L, "1EM", "1ª Série", "TARDE", null, 12)));

        mockMvc.perform(get("/api/relatorios/ocupacao").param("anoLetivo", "2026"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.capacidadeTotal").value(30))
                .andExpect(jsonPath("$.matriculadosTotal").value(39))
                .andExpect(jsonPath("$.turmas[0].vagas").value(3))
                .andExpect(jsonPath("$.turmas[0].percentualOcupacao").value(90.0))
                .andExpect(jsonPath("$.turmas[1].vagas").doesNotExist());
        byte[] csv = mockMvc.perform(get("/api/relatorios/ocupacao").param("anoLetivo", "2026").param("formato", "csv"))
                .andExpect(content().contentType("text/csv;charset=UTF-8"))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(new String(csv, StandardCharsets.UTF_8))
                .contains("Turma;Nome;Turno;Capacidade;Matriculados;Vagas;Ocupação (%)", "9A;9º Ano A;MANHA;30;27;3;90,0", "1EM;1ª Série;TARDE;;12;;");
    }

    @Test
    void desempenhoEmPdfComUmaLinhaPorDisciplina() throws Exception {
        when(desempenhoService.gerar(1L, null)).thenReturn(new DesempenhoResponse(1L, "9A", "9º Ano A", 2026, new BigDecimal("6.0"),
                List.of(new DesempenhoDisciplina(3L, "MAT", "Matemática", 4, 3, new BigDecimal("6.17"), new BigDecimal("9.00"),
                        new BigDecimal("4.50"), 1, 1, 1, 1))));

        byte[] pdf = mockMvc.perform(get("/api/relatorios/desempenho").param("turmaId", "1").param("formato", "pdf"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition", startsWith("attachment; filename=\"desempenho-9A-")))
                .andReturn().getResponse().getContentAsByteArray();
        PdfReader leitor = new PdfReader(pdf);
        assertThat(new PdfTextExtractor(leitor).getTextFromPage(1)).contains("Desempenho da turma 9A", "Matemática", "6,17", "4,50");
        leitor.close();
    }

    @Test
    void desempenhoExigeATurmaEFormatoValido() throws Exception {
        mockMvc.perform(get("/api/relatorios/desempenho")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/relatorios/ocupacao").param("formato", "doc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erros.formato").exists());
    }
}
