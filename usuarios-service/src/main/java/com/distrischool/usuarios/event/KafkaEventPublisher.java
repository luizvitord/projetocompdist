package com.distrischool.usuarios.event;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

/**
 * Grava os eventos de domínio na outbox, na mesma transação da operação de negócio (mesmo padrão do
 * gestao-escolar-service): o evento existe se, e somente se, a operação foi confirmada. O
 * {@link OutboxRelay} publica no Kafka depois do commit, inclusive se o Kafka estiver fora do ar
 * neste momento.
 * <p>
 * O payload é serializado aqui pelo mesmo serializador do produtor (JacksonJsonSerializer, sem
 * cabeçalhos de tipo); o relay envia esses bytes como estão.
 * <p>
 * {@code MANDATORY}: um evento publicado fora de uma transação é erro de programação e falha na hora.
 * Os logs trazem só o tópico e a chave.
 */
@Slf4j
@Component
public class KafkaEventPublisher {

    private final OutboxRepository outbox;
    private final JacksonJsonSerializer<Object> serializer = new JacksonJsonSerializer<>();

    public KafkaEventPublisher(OutboxRepository outbox, ProducerFactory<?, ?> producerFactory) {
        this.outbox = outbox;
        serializer.configure(producerFactory.getConfigurationProperties(), false);
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(PasswordResetRequestedEvent event) {
        gravar(KafkaTopics.PASSWORD_RESET_REQUESTED, event.usuarioId(), event);
    }

    private void gravar(String topic, Long key, Object event) {
        String payload = new String(serializer.serialize(topic, event), StandardCharsets.UTF_8);
        outbox.inserir(topic, String.valueOf(key), payload);
        log.debug("Evento gravado na outbox para o tópico {} (chave {})", topic, key);
    }
}
