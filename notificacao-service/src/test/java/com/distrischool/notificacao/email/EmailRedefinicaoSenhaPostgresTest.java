package com.distrischool.notificacao.email;

import com.distrischool.notificacao.seguranca.TestTokens;
import com.distrischool.notificacao.evento.KafkaTopics;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.cloud.stream.binder.test.InputDestination;
import org.springframework.cloud.stream.binder.test.TestChannelBinderConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * O consumidor de {@code password.reset.requested} com o test binder do Spring Cloud Stream no
 * lugar do Kafka e um PostgreSQL 17 real: binding, leitura do JSON, idempotência pela tabela
 * {@code email_enviado} (migration V2) e rollback do registro quando o SMTP falha. O SMTP é
 * simulado. Precisa do Docker; sem ele, a classe é pulada.
 */
@SpringBootTest(properties = {
        "spring.cloud.stream.bindings.passwordResetRequested-in-0.consumer.back-off-initial-interval=10",
        "spring.cloud.stream.bindings.passwordResetRequested-in-0.consumer.back-off-max-interval=20",
        // O health indicator de e-mail precisa de um JavaMailSenderImpl, e aqui o SMTP e simulado
        "management.health.mail.enabled=false"
})
@Import(TestChannelBinderConfiguration.class)
@Testcontainers(disabledWithoutDocker = true)
class EmailRedefinicaoSenhaPostgresTest {

    @DynamicPropertySource
    static void segredoDoTeste(DynamicPropertyRegistry registry) {
        registry.add("JWT_SECRET", () -> TestTokens.SEGREDO);
    }

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    private static final String EVENTO = """
            {"eventId":"%s","occurredAt":"%s","usuarioId":12,"nome":"Ana Souza","email":"ana@escola.test",
             "linkRedefinicao":"http://localhost:5173/redefinir-senha?token=abc","expiraEm":"%s"}
            """;

    @Autowired
    private InputDestination kafka;

    @MockitoBean
    private JavaMailSender mailSender;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MeterRegistry meterRegistry;

    @BeforeEach
    void preparar() {
        jdbc.update("TRUNCATE email_enviado");
        when(mailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
    }

    private static String evento(UUID eventId) {
        Instant agora = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        return EVENTO.formatted(eventId, agora, agora.plus(30, ChronoUnit.MINUTES));
    }

    private void publicar(String payload) {
        kafka.send(MessageBuilder.withPayload(payload.getBytes(StandardCharsets.UTF_8))
                .setHeader(KafkaHeaders.RECEIVED_KEY, "12".getBytes(StandardCharsets.UTF_8))
                .build(), KafkaTopics.PASSWORD_RESET_REQUESTED);
    }

    private long registros(UUID eventId) {
        return jdbc.queryForObject("SELECT count(*) FROM email_enviado WHERE event_id = ?", Long.class, eventId);
    }

    @Test
    void oMesmoEventoEntregueDuasVezesEnviaUmEmailSo() {
        UUID eventId = UUID.randomUUID();
        String payload = evento(eventId);

        publicar(payload);
        publicar(payload);

        verify(mailSender, times(1)).send(any(MimeMessage.class));
        assertThat(registros(eventId)).isEqualTo(1);
        // Só ids na tabela, nenhum dado pessoal
        assertThat(jdbc.queryForObject("SELECT usuario_id FROM email_enviado WHERE event_id = ?", Long.class, eventId))
                .isEqualTo(12L);

        // Outro pedido (novo eventId) gera outro e-mail
        publicar(evento(UUID.randomUUID()));
        verify(mailSender, times(2)).send(any(MimeMessage.class));
    }

    @Test
    void falhaDoSmtpDesfazORegistroETentaTresVezes() {
        UUID eventId = UUID.randomUUID();
        double falhasAntes = meterRegistry.get("emails.falhas").counter().count();
        doThrow(new MailSendException("SMTP fora do ar")).when(mailSender).send(any(MimeMessage.class));

        publicar(evento(eventId));

        verify(mailSender, times(3)).send(any(MimeMessage.class));
        assertThat(registros(eventId)).isZero();
        assertThat(meterRegistry.get("emails.falhas").counter().count() - falhasAntes).isEqualTo(3);

        // A reentrega (ex.: da DLT) com o SMTP de volta envia normalmente
        clearInvocations(mailSender);
        doNothing().when(mailSender).send(any(MimeMessage.class));
        publicar(evento(eventId));
        verify(mailSender, times(1)).send(any(MimeMessage.class));
        assertThat(registros(eventId)).isEqualTo(1);
    }

    @Test
    void payloadInvalidoNaoERepetidoNemEnviado() {
        publicar("{\"eventId\":\"nao-e-uuid\"");

        verify(mailSender, never()).send(any(MimeMessage.class));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM email_enviado", Long.class)).isZero();
    }
}
