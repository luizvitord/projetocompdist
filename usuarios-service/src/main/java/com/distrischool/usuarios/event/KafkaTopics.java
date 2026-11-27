package com.distrischool.usuarios.event;

/** Tópicos publicados por este serviço. */
public final class KafkaTopics {

    /** Consumido pelo notificacao-service, que envia o e-mail com o link. */
    public static final String PASSWORD_RESET_REQUESTED = "password.reset.requested";

    private KafkaTopics() {
    }
}
