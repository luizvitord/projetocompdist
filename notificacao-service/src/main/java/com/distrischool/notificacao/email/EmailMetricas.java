package com.distrischool.notificacao.email;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Métricas dos e-mails. No Prometheus:
 * <ul>
 *   <li>{@code emails_enviados_total{tipo}}: e-mails aceitos pelo servidor SMTP (reentregas não contam);</li>
 *   <li>{@code emails_falhas_total{tipo}}: tentativas de envio que falharam (cada nova tentativa conta).</li>
 * </ul>
 * Registradas na subida, para aparecerem com zero antes do primeiro e-mail.
 */
@Component
public class EmailMetricas {

    private final Counter enviadosRedefinicao;
    private final Counter falhasRedefinicao;

    public EmailMetricas(MeterRegistry registry) {
        enviadosRedefinicao = Counter.builder("emails.enviados")
                .description("E-mails enviados, por tipo")
                .tag("tipo", EmailEnviadoRepository.TIPO_REDEFINICAO_SENHA)
                .register(registry);
        falhasRedefinicao = Counter.builder("emails.falhas")
                .description("Tentativas de envio de e-mail que falharam, por tipo")
                .tag("tipo", EmailEnviadoRepository.TIPO_REDEFINICAO_SENHA)
                .register(registry);
    }

    public void redefinicaoEnviada() {
        enviadosRedefinicao.increment();
    }

    public void falhaRedefinicao() {
        falhasRedefinicao.increment();
    }
}
