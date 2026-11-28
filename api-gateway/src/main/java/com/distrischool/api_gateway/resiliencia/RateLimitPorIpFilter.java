package com.distrischool.api_gateway.resiliencia;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.function.HandlerFilterFunction;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

import java.util.concurrent.TimeUnit;

/**
 * Limita um {@code POST} público por IP de origem (token bucket do Bucket4j): o login, contra força
 * bruta de senhas, e as rotas de recuperação de senha, contra envio de e-mails em massa. Excedido o
 * limite, responde 429 com ProblemDetail e {@code Retry-After}, sem chegar ao usuarios-service.
 * Cada instância tem os próprios buckets, então cada rota tem um limite independente.
 * <p>
 * O IP é o {@code remoteAddr} da requisição; com {@code server.forward-headers-strategy=native}, o
 * Tomcat o preenche a partir do {@code X-Forwarded-For} enviado pelos proxies da rede interna
 * (nginx do frontend, Ingress). Os buckets ficam em memória, por réplica do gateway; um bucket
 * sem uso por um período inteiro já estaria cheio de novo, então pode sair do cache.
 * <p>
 * O filtro Bucket4j do Spring Cloud Gateway responde 429 sem corpo e exige um ProxyManager
 * assíncrono; por isso este filtro usa o Bucket4j diretamente.
 */
public class RateLimitPorIpFilter implements HandlerFilterFunction<ServerResponse, ServerResponse> {

    public static final String LOGIN = "/api/auth/login";
    public static final String ESQUECI_SENHA = "/api/auth/esqueci-senha";
    public static final String REDEFINIR_SENHA = "/api/auth/redefinir-senha";

    private final String caminho;
    private final ResilienciaProperties.Limite config;
    private final String titulo;
    private final Cache<String, Bucket> buckets;

    /**
     * @param caminho rota limitada (só {@code POST})
     * @param titulo  título do ProblemDetail, também usado no início do detalhe
     */
    public RateLimitPorIpFilter(String caminho, ResilienciaProperties.Limite config, String titulo) {
        this.caminho = caminho;
        this.config = config;
        this.titulo = titulo;
        this.buckets = Caffeine.newBuilder()
                .maximumSize(100_000)
                .expireAfterAccess(config.periodo())
                .build();
    }

    public static RateLimitPorIpFilter login(ResilienciaProperties.Limite config) {
        return new RateLimitPorIpFilter(LOGIN, config, "Muitas tentativas de login");
    }

    public static RateLimitPorIpFilter esqueciSenha(ResilienciaProperties.Limite config) {
        return new RateLimitPorIpFilter(ESQUECI_SENHA, config, "Muitos pedidos de redefinição de senha");
    }

    public static RateLimitPorIpFilter redefinirSenha(ResilienciaProperties.Limite config) {
        return new RateLimitPorIpFilter(REDEFINIR_SENHA, config, "Muitas tentativas de redefinição de senha");
    }

    @Override
    public ServerResponse filter(ServerRequest request, HandlerFunction<ServerResponse> next) throws Exception {
        if (!HttpMethod.POST.equals(request.method())
                || !caminho.equals(request.requestPath().pathWithinApplication().value())) {
            return next.handle(request);
        }
        Bucket bucket = buckets.get(request.servletRequest().getRemoteAddr(), ip -> novoBucket());
        ConsumptionProbe consumo = bucket.tryConsumeAndReturnRemaining(1);
        if (consumo.isConsumed()) {
            return next.handle(request);
        }
        long segundos = Math.max(1, TimeUnit.NANOSECONDS.toSeconds(consumo.getNanosToWaitForRefill() + 999_999_999L));
        HttpStatus status = HttpStatus.TOO_MANY_REQUESTS;
        return Problemas.builder(status)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(segundos))
                .body(Problemas.corpo(status, titulo,
                        titulo + ". Aguarde " + segundos + " segundos e tente novamente.", request));
    }

    private Bucket novoBucket() {
        return Bucket.builder()
                .addLimit(limite -> limite.capacity(config.tentativas()).refillGreedy(config.tentativas(), config.periodo()))
                .build();
    }
}
