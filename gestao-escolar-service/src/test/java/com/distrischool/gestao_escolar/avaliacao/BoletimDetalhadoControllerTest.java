package com.distrischool.gestao_escolar.avaliacao;

import com.distrischool.gestao_escolar.avaliacao.BoletimDetalhadoService.AvaliacaoNota;
import com.distrischool.gestao_escolar.avaliacao.BoletimDetalhadoService.Bimestre;
import com.distrischool.gestao_escolar.avaliacao.BoletimDetalhadoService.BoletimDetalhadoResponse;
import com.distrischool.gestao_escolar.avaliacao.BoletimDetalhadoService.Disciplina;
import com.distrischool.gestao_escolar.common.RecursoNaoEncontradoException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BoletimDetalhadoController.class)
class BoletimDetalhadoControllerTest {

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private BoletimDetalhadoService service;

    @Test
    void notasPorDisciplinaEBimestre() throws Exception {
        when(service.gerar(1L, 2026)).thenReturn(new BoletimDetalhadoResponse(1L, 2026, List.of(new Disciplina(3L, "MAT", "Matemática",
                List.of(new Bimestre(1, 2, 1, 1, List.of(
                        new AvaliacaoNota(10L, 12L, "9A", "Prova 1", TipoAvaliacao.PROVA, LocalDate.of(2026, 3, 10),
                                BigDecimal.ONE, new BigDecimal("10.00"), 40L, new BigDecimal("8.50"), SituacaoNota.LANCADA),
                        new AvaliacaoNota(11L, 12L, "9A", "Trabalho", TipoAvaliacao.TRABALHO, LocalDate.of(2026, 3, 20),
                                new BigDecimal("2.00"), new BigDecimal("5.00"), null, null, SituacaoNota.PENDENTE))))))));

        mockMvc.perform(get("/api/alunos/1/notas").param("anoLetivo", "2026"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.disciplinas[0].nome").value("Matemática"))
                .andExpect(jsonPath("$.disciplinas[0].bimestres[0].bimestre").value(1))
                .andExpect(jsonPath("$.disciplinas[0].bimestres[0].pendentes").value(1))
                .andExpect(jsonPath("$.disciplinas[0].bimestres[0].avaliacoes[0].descricao").value("Prova 1"))
                .andExpect(jsonPath("$.disciplinas[0].bimestres[0].avaliacoes[0].tipo").value("PROVA"))
                .andExpect(jsonPath("$.disciplinas[0].bimestres[0].avaliacoes[0].data").value("2026-03-10"))
                .andExpect(jsonPath("$.disciplinas[0].bimestres[0].avaliacoes[0].nota").value(8.5))
                .andExpect(jsonPath("$.disciplinas[0].bimestres[0].avaliacoes[0].situacao").value("LANCADA"))
                .andExpect(jsonPath("$.disciplinas[0].bimestres[0].avaliacoes[1].peso").value(2.0))
                .andExpect(jsonPath("$.disciplinas[0].bimestres[0].avaliacoes[1].notaMaxima").value(5.0))
                .andExpect(jsonPath("$.disciplinas[0].bimestres[0].avaliacoes[1].nota").doesNotExist())
                .andExpect(jsonPath("$.disciplinas[0].bimestres[0].avaliacoes[1].situacao").value("PENDENTE"));
    }

    @Test
    void exigeOAnoLetivoE404SemMatricula() throws Exception {
        mockMvc.perform(get("/api/alunos/1/notas")).andExpect(status().isBadRequest());
        verify(service, never()).gerar(any(), any());

        when(service.gerar(1L, 2024)).thenThrow(new RecursoNaoEncontradoException("Matrícula do aluno 1 no ano letivo", 2024));
        mockMvc.perform(get("/api/alunos/1/notas").param("anoLetivo", "2024")).andExpect(status().isNotFound());
    }
}
