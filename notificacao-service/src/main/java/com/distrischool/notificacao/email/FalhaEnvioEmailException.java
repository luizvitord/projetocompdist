package com.distrischool.notificacao.email;

/**
 * O servidor SMTP recusou ou não recebeu a mensagem. É temporária na maioria dos casos, então o
 * binder tenta de novo. A mensagem traz só o id do evento e o tipo do erro, nunca o endereço.
 */
public class FalhaEnvioEmailException extends RuntimeException {

    public FalhaEnvioEmailException(String message) {
        super(message);
    }
}
