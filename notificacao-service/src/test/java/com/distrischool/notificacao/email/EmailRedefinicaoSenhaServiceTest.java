package com.distrischool.notificacao.email;

import com.distrischool.notificacao.common.MensagemInvalidaException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Envio do e-mail de redefinição sem Spring: SMTP e registro simulados, relógio fixo. */
class EmailRedefinicaoSenhaServiceTest {

    private static final Instant AGORA = Instant.parse("2026-11-27T12:00:00Z");
    private static final UUID EVENTO = UUID.fromString("3f2c1d7e-9a4b-4c1e-8f00-1234567890ab");
    private static final String LINK = "http://localhost:5173/redefinir-senha?token=Abc_123-xyz";

    private JavaMailSender mailSender;
    private EmailEnviadoRepository registro;
    private SimpleMeterRegistry meterRegistry;
    private EmailRedefinicaoSenhaService service;

    @BeforeEach
    void preparar() {
        mailSender = mock(JavaMailSender.class);
        when(mailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        registro = mock(EmailEnviadoRepository.class);
        when(registro.registrarSeNovo(any(), anyString(), anyLong(), any())).thenReturn(true);
        meterRegistry = new SimpleMeterRegistry();
        service = new EmailRedefinicaoSenhaService(mailSender, registro, new EmailMetricas(meterRegistry),
                new EmailProperties("DistriSchool <nao-responda@distrischool.local>", ZoneId.of("America/Sao_Paulo")),
                Clock.fixed(AGORA, ZoneOffset.UTC));
    }

    private static PasswordResetRequestedMessage evento(String nome, String email, String link, Instant expiraEm) {
        return new PasswordResetRequestedMessage(EVENTO, AGORA, 12L, nome, email, link, expiraEm);
    }

    private static PasswordResetRequestedMessage valido() {
        return evento("Ana Souza", "ana@escola.test", LINK, Instant.parse("2026-11-27T12:30:00Z"));
    }

    private MimeMessage enviada() {
        ArgumentCaptor<MimeMessage> mensagem = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(mensagem.capture());
        return mensagem.getValue();
    }

    private double contador(String nome) {
        return meterRegistry.get(nome).tag("tipo", "REDEFINICAO_SENHA").counter().count();
    }

    @Test
    void enviaOEmailComAssuntoLinkEExpiracaoNoFusoDeBrasilia() throws Exception {
        service.processar(valido());

        MimeMessage mensagem = enviada();
        assertThat(mensagem.getSubject()).isEqualTo("DistriSchool – redefinição de senha");
        assertThat(((InternetAddress) mensagem.getAllRecipients()[0]).getAddress()).isEqualTo("ana@escola.test");
        assertThat(((InternetAddress) mensagem.getFrom()[0]).getAddress()).isEqualTo("nao-responda@distrischool.local");

        PartesEmail partes = PartesEmail.de(mensagem);
        // 12:30 UTC = 09:30 em São Paulo
        assertThat(partes.texto()).contains("Olá, Ana Souza.", LINK, "27/11/2026 às 09:30", "só pode ser usado uma vez");
        assertThat(partes.html()).contains("href=\"" + LINK + "\"", "27/11/2026 às 09:30");
        verify(registro).registrarSeNovo(EVENTO, "REDEFINICAO_SENHA", 12L, AGORA);
        assertThat(contador("emails.enviados")).isEqualTo(1);
        assertThat(contador("emails.falhas")).isZero();
    }

    @Test
    void reentregaDoMesmoEventoNaoEnviaDeNovo() {
        when(registro.registrarSeNovo(eq(EVENTO), anyString(), anyLong(), any())).thenReturn(true, false);

        service.processar(valido());
        service.processar(valido());

        verify(mailSender).send(any(MimeMessage.class));
        assertThat(contador("emails.enviados")).isEqualTo(1);
    }

    @Test
    void eventoQueChegaDepoisDeExpirarNaoEEnviado() {
        service.processar(evento("Ana", "ana@escola.test", LINK, AGORA));

        verify(registro, never()).registrarSeNovo(any(), anyString(), anyLong(), any());
        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void falhaDoSmtpContaAFalhaEPropagaSemOEndereco() {
        doThrow(new MailSendException("Falha para ana@escola.test")).when(mailSender).send(any(MimeMessage.class));

        assertThatThrownBy(() -> service.processar(valido()))
                .isInstanceOf(FalhaEnvioEmailException.class)
                .hasMessageContaining(EVENTO.toString())
                .hasMessageNotContaining("ana@escola.test")
                .hasNoCause();
        assertThat(contador("emails.falhas")).isEqualTo(1);
        assertThat(contador("emails.enviados")).isZero();
    }

    @Test
    void nomeComHtmlEEscapadoNoCorpoHtml() throws Exception {
        service.processar(evento("<b>Ana</b>", "ana@escola.test", LINK, Instant.parse("2026-11-27T12:30:00Z")));

        assertThat(PartesEmail.de(enviada()).html()).contains("&lt;b&gt;Ana&lt;/b&gt;").doesNotContain("<b>Ana</b>");
    }

    @Test
    void eventoForaDoContratoNaoEEnviado() {
        Instant expira = Instant.parse("2026-11-27T12:30:00Z");
        for (PasswordResetRequestedMessage invalido : new PasswordResetRequestedMessage[]{
                new PasswordResetRequestedMessage(null, AGORA, 12L, "Ana", "ana@escola.test", LINK, expira),
                new PasswordResetRequestedMessage(EVENTO, AGORA, null, "Ana", "ana@escola.test", LINK, expira),
                evento("Ana", " ", LINK, expira),
                evento("Ana", "ana@escola.test", null, expira),
                evento("Ana", "ana@escola.test", "javascript:alert(1)", expira),
                evento("Ana", "ana@escola.test", LINK, null)}) {
            assertThatThrownBy(() -> service.processar(invalido))
                    .as(invalido.toString())
                    .isInstanceOf(MensagemInvalidaException.class)
                    .hasMessageStartingWith("password.reset.requested:");
        }
        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void toStringDoEventoNaoTemDadosPessoais() {
        assertThat(valido().toString()).doesNotContain("Ana", "ana@escola.test", "token").contains(EVENTO.toString());
    }
}
