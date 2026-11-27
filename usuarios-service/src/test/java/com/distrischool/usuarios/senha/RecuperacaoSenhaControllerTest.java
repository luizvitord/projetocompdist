package com.distrischool.usuarios.senha;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RecuperacaoSenhaController.class)
class RecuperacaoSenhaControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RecuperacaoSenhaService service;

    private MvcResult esqueci(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/esqueci-senha")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"" + email + "\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.mensagem").value(RecuperacaoSenhaService.MENSAGEM_SOLICITACAO))
                .andReturn();
    }

    @Test
    void pedidoResponde202ComAMesmaRespostaParaQualquerEmail() throws Exception {
        // O serviço decide em silêncio; a resposta HTTP nunca muda
        String cadastrado = esqueci("ana@escola.test").getResponse().getContentAsString();
        String inexistente = esqueci("ninguem@escola.test").getResponse().getContentAsString();

        assertThat(inexistente).isEqualTo(cadastrado);
        verify(service).solicitar("ana@escola.test");
        verify(service).solicitar("ninguem@escola.test");
    }

    @Test
    void emailMalFormadoE400ComOCampo() throws Exception {
        mockMvc.perform(post("/api/auth/esqueci-senha")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"nao-e-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erros.email").exists());
        verify(service, never()).solicitar(anyString());
    }

    @Test
    void redefinicaoComTokenValidoResponde204() throws Exception {
        mockMvc.perform(post("/api/auth/redefinir-senha")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\": \"abc\", \"senha\": \"nova-senha\"}"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        verify(service).redefinir("abc", "nova-senha");
    }

    @Test
    void linkInvalidoE400ComMensagemGenerica() throws Exception {
        doThrow(new LinkInvalidoException()).when(service).redefinir(anyString(), anyString());

        mockMvc.perform(post("/api/auth/redefinir-senha")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\": \"vencido\", \"senha\": \"nova-senha\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Link inválido ou expirado"));
    }

    @Test
    void senhaForaDasRegrasDoCadastroE400() throws Exception {
        for (String senha : new String[]{"12345", "x".repeat(73)}) {
            mockMvc.perform(post("/api/auth/redefinir-senha")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"token\": \"abc\", \"senha\": \"" + senha + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.erros.senha").exists());
        }
        verify(service, never()).redefinir(anyString(), anyString());
    }
}
