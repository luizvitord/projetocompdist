package com.distrischool.gestao_escolar.aluno;

import com.distrischool.gestao_escolar.common.RelogioConfig;
import com.distrischool.gestao_escolar.relatorio.FormatoRelatorio;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ExportacaoAlunosController.class)
@Import(RelogioConfig.class)
class ExportacaoAlunosControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ExportacaoAlunosService service;

    @Test
    void csvComoAnexoComOsFiltrosDaListagem() throws Exception {
        when(service.exportar(any(), eq(FormatoRelatorio.CSV), any())).thenAnswer(inv -> {
            inv.getArgument(2, OutputStream.class).write("﻿Matrícula;Nome\r\n".getBytes(StandardCharsets.UTF_8));
            return 1L;
        });

        MvcResult iniciado = mockMvc.perform(get("/api/alunos/exportar").param("formato", "csv")
                        .param("busca", "ana").param("turmaId", "3"))
                .andExpect(request().asyncStarted())
                .andReturn();
        mockMvc.perform(asyncDispatch(iniciado))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/csv;charset=UTF-8"))
                .andExpect(header().string("Content-Disposition", matchesPattern("attachment; filename=\"alunos-\\d{8}\\.csv\".*")))
                .andExpect(header().string("Cache-Control", "no-store"));

        ArgumentCaptor<ExportacaoAlunosService.Filtros> filtros = ArgumentCaptor.forClass(ExportacaoAlunosService.Filtros.class);
        verify(service).exportar(filtros.capture(), eq(FormatoRelatorio.CSV), any());
        assertThat(filtros.getValue()).isEqualTo(new ExportacaoAlunosService.Filtros(null, null, 3L, "ana"));
    }

    @Test
    void pdfComTipoENomeProprios() throws Exception {
        when(service.exportar(any(), eq(FormatoRelatorio.PDF), any())).thenReturn(0L);

        MvcResult iniciado = mockMvc.perform(get("/api/alunos/exportar").param("formato", "PDF")).andReturn();
        mockMvc.perform(asyncDispatch(iniciado))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition", matchesPattern("attachment; filename=\"alunos-\\d{8}\\.pdf\".*")));
    }

    @Test
    void formatoAusenteDesconhecidoOuJsonE400() throws Exception {
        mockMvc.perform(get("/api/alunos/exportar")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/alunos/exportar").param("formato", "xlsx"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erros.formato").exists());
        mockMvc.perform(get("/api/alunos/exportar").param("formato", "json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erros.formato").exists());
        mockMvc.perform(get("/api/alunos/exportar").param("formato", "csv").param("busca", "x".repeat(101)))
                .andExpect(status().isBadRequest());
        verify(service, never()).exportar(any(), any(), any());
    }
}
