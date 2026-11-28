package com.distrischool.usuarios.senha;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Rotas públicas: o api-gateway as libera sem token e limita as tentativas por IP. */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class RecuperacaoSenhaController {

    private final RecuperacaoSenhaService service;

    /** Sempre 202 com a mesma mensagem, exista o e-mail ou não. */
    @PostMapping("/esqueci-senha")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MensagemResponse esqueciSenha(@Valid @RequestBody EsqueciSenhaRequest request) {
        service.solicitar(request.email());
        return new MensagemResponse(RecuperacaoSenhaService.MENSAGEM_SOLICITACAO);
    }

    /** 204 com a senha trocada; 400 "Link inválido ou expirado" para qualquer token que não sirva. */
    @PostMapping("/redefinir-senha")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void redefinirSenha(@Valid @RequestBody RedefinicaoSenhaRequest request) {
        service.redefinir(request.token(), request.senha());
    }
}
