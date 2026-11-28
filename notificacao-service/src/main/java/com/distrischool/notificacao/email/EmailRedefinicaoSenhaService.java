package com.distrischool.notificacao.email;

import com.distrischool.notificacao.common.MensagemInvalidaException;
import com.distrischool.notificacao.evento.KafkaTopics;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;

/**
 * Envia o e-mail com o link de redefinição de senha ({@code password.reset.requested}).
 * <p>
 * <b>Idempotência pelo {@code eventId}</b>: o envio é registrado em {@code email_enviado} na mesma
 * transação. Um evento já registrado não é enviado de novo. Se o SMTP falhar, a exceção desfaz o
 * registro e o binder tenta de novo (3 tentativas, depois a DLT {@code password.reset.requested.DLT}).
 * Única janela de duplicidade: o servidor SMTP aceitar a mensagem e o pod cair antes do commit; na
 * reentrega o usuário recebe um segundo e-mail com o mesmo link (o token continua de uso único).
 * <p>
 * Um evento que chega depois de {@code expiraEm} (ex.: o serviço ficou fora do ar) não é enviado:
 * o link já não funcionaria. Os logs trazem só o {@code eventId} e o id do usuário, nunca o
 * endereço, o nome ou o link.
 */
@Slf4j
@Service
@EnableConfigurationProperties(EmailProperties.class)
public class EmailRedefinicaoSenhaService {

    private static final String TOPICO = KafkaTopics.PASSWORD_RESET_REQUESTED;

    private final JavaMailSender mailSender;
    private final EmailEnviadoRepository registro;
    private final EmailMetricas metricas;
    private final EmailProperties properties;
    private final Clock clock;

    public EmailRedefinicaoSenhaService(JavaMailSender mailSender, EmailEnviadoRepository registro,
                                        EmailMetricas metricas, EmailProperties properties, Clock clock) {
        this.mailSender = mailSender;
        this.registro = registro;
        this.metricas = metricas;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public void processar(PasswordResetRequestedMessage evento) {
        validar(evento);
        Instant agora = clock.instant();
        if (!evento.expiraEm().isAfter(agora)) {
            log.info("Evento {} de redefinição de senha (usuário {}) chegou depois de expirar; e-mail não enviado",
                    evento.eventId(), evento.usuarioId());
            return;
        }
        if (!registro.registrarSeNovo(evento.eventId(), EmailEnviadoRepository.TIPO_REDEFINICAO_SENHA,
                evento.usuarioId(), agora)) {
            log.info("E-mail do evento {} (usuário {}) já foi enviado; reentrega ignorada",
                    evento.eventId(), evento.usuarioId());
            return;
        }

        MimeMessage mensagem = montar(evento);
        try {
            mailSender.send(mensagem);
        } catch (MailException ex) {
            metricas.falhaRedefinicao();
            // A mensagem original pode citar o endereço do destinatário: só o tipo vai adiante
            throw new FalhaEnvioEmailException("Falha ao enviar o e-mail do evento " + evento.eventId()
                    + " (" + ex.getClass().getSimpleName() + ")");
        }
        metricas.redefinicaoEnviada();
        log.info("E-mail de redefinição de senha enviado (evento {}, usuário {})", evento.eventId(), evento.usuarioId());
    }

    private MimeMessage montar(PasswordResetRequestedMessage evento) {
        ConteudoEmailRedefinicao conteudo = ConteudoEmailRedefinicao.de(evento, properties.fuso());
        try {
            MimeMessage mensagem = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mensagem, true, StandardCharsets.UTF_8.name());
            helper.setFrom(properties.remetente());
            helper.setTo(evento.email().trim());
            helper.setSubject(conteudo.assunto());
            helper.setText(conteudo.texto(), conteudo.html());
            return mensagem;
        } catch (MessagingException ex) {
            // Endereço mal formado: repetir não resolve, o registro vai direto para a DLT
            throw new MensagemInvalidaException(TOPICO + ": e-mail do destinatário inválido ("
                    + ex.getClass().getSimpleName() + ")");
        }
    }

    private static void validar(PasswordResetRequestedMessage evento) {
        obrigatorio(evento.eventId(), "eventId");
        obrigatorio(evento.usuarioId(), "usuarioId");
        obrigatorio(evento.expiraEm(), "expiraEm");
        if (evento.email() == null || evento.email().isBlank()) {
            throw new MensagemInvalidaException(TOPICO + ": campo email ausente");
        }
        String link = evento.linkRedefinicao();
        if (link == null || !(link.startsWith("https://") || link.startsWith("http://"))) {
            throw new MensagemInvalidaException(TOPICO + ": campo linkRedefinicao ausente ou inválido");
        }
    }

    private static void obrigatorio(Object valor, String campo) {
        if (valor == null) {
            throw new MensagemInvalidaException(TOPICO + ": campo " + campo + " ausente");
        }
    }
}
