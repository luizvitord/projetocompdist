package com.distrischool.gestao_administrativa.calendario;

import com.distrischool.gestao_administrativa.common.ParametroInvalidoException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CalendarioController.class)
class CalendarioControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CalendarioService service;

    private static EventoCalendarioResponse feriado() {
        return new EventoCalendarioResponse(5L, "Proclamação da República", null, TipoEventoCalendario.FERIADO,
                LocalDate.parse("2026-11-15"), LocalDate.parse("2026-11-15"), null, null, null);
    }

    @Test
    void listaPorPeriodoETurma() throws Exception {
        when(service.buscar(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), 12L)).thenReturn(List.of(feriado()));

        mockMvc.perform(get("/api/calendario/eventos").param("inicio", "2026-11-01").param("fim", "2026-11-30")
                        .param("turmaId", "12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].tipo").value("FERIADO"))
                .andExpect(jsonPath("$[0].dataInicio").value("2026-11-15"))
                .andExpect(jsonPath("$[0].turmaId").doesNotExist());
    }

    @Test
    void periodoObrigatorioEEmFormatoIso() throws Exception {
        mockMvc.perform(get("/api/calendario/eventos").param("inicio", "2026-11-01"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/calendario/eventos").param("inicio", "01/11/2026").param("fim", "2026-11-30"))
                .andExpect(status().isBadRequest());
        verify(service, never()).buscar(any(), any(), any());
    }

    @Test
    void criaEventoCom201() throws Exception {
        when(service.criar(any())).thenReturn(feriado());

        mockMvc.perform(post("/api/calendario/eventos").contentType(MediaType.APPLICATION_JSON).content("""
                        {"titulo": "Proclamação da República", "tipo": "FERIADO",
                         "dataInicio": "2026-11-15", "dataFim": "2026-11-15"}
                        """))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"));
    }

    @Test
    void fimAntesDoInicioTipoDesconhecidoETituloVazioSao400() throws Exception {
        mockMvc.perform(post("/api/calendario/eventos").contentType(MediaType.APPLICATION_JSON).content("""
                        {"titulo": " ", "tipo": "FERIADO", "dataInicio": "2026-11-15", "dataFim": "2026-11-14"}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erros.titulo").exists())
                .andExpect(jsonPath("$.erros.periodoValido").value("a data de fim deve ser igual ou posterior à data de início"));
        mockMvc.perform(post("/api/calendario/eventos").contentType(MediaType.APPLICATION_JSON).content("""
                        {"titulo": "X", "tipo": "FESTA", "dataInicio": "2026-11-15", "dataFim": "2026-11-15"}
                        """))
                .andExpect(status().isBadRequest());
        verify(service, never()).criar(any());
    }

    @Test
    void excluiCom204() throws Exception {
        mockMvc.perform(delete("/api/calendario/eventos/5")).andExpect(status().isNoContent());
        verify(service).excluir(5L);
    }

    @Test
    void periodoInvertidoOuLongoDemaisE400NoServico() {
        CalendarioService real = new CalendarioService(mock(EventoCalendarioRepository.class), null);

        assertThatThrownBy(() -> real.buscar(LocalDate.parse("2026-11-30"), LocalDate.parse("2026-11-01"), null))
                .isInstanceOf(ParametroInvalidoException.class);
        assertThatThrownBy(() -> real.buscar(LocalDate.parse("2026-01-01"), LocalDate.parse("2027-06-01"), null))
                .isInstanceOf(ParametroInvalidoException.class)
                .hasMessageContaining("400 dias");
    }
}
