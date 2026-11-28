package com.distrischool.api_gateway.config;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayConfigTest {

    private static HttpServer escolar;
    private static HttpServer administrativa;
    private static HttpServer usuarios;
    private static HttpServer notificacao;

    @LocalServerPort
    private int port;

    @BeforeAll
    static void startUpstreams() throws IOException {
        escolar = upstream();
        escolar.createContext("/api/alunos/7/boletim", exchange -> respond(exchange, 200,
                exchange.getRequestURI().getPath() + "?" + exchange.getRequestURI().getQuery()));
        escolar.createContext("/api/alunos/eco-authorization", exchange -> respond(exchange, 200,
                String.valueOf(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION))));
        escolar.createContext("/api/matriculas/9/status", exchange -> respond(exchange, 409,
                "{\"type\":\"about:blank\",\"status\":409,\"detail\":\"Transição inválida\"}",
                "application/problem+json"));
        escolar.start();

        administrativa = upstream();
        administrativa.createContext("/api/turmas", exchange -> respond(exchange, 200,
                exchange.getRequestURI().getPath() + "?" + exchange.getRequestURI().getQuery()));
        administrativa.createContext("/api/relatorios", exchange -> respond(exchange, 200,
                "administrativa " + exchange.getRequestURI().getPath()));
        escolar.createContext("/api/relatorios", exchange -> respond(exchange, 200,
                "escolar " + exchange.getRequestURI().getPath()));
        administrativa.createContext("/api/calendario", exchange -> respond(exchange, 200,
                "administrativa " + exchange.getRequestURI().getPath() + "?" + exchange.getRequestURI().getQuery()));
        administrativa.start();

        usuarios = upstream();
        usuarios.createContext("/api/auth/login", exchange -> respond(exchange, 200,
                exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath()));
        usuarios.start();

        notificacao = upstream();
        notificacao.createContext("/api/notificacoes", exchange -> respond(exchange, 200,
                exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath() + " "
                        + exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION)));
        notificacao.createContext("/notificacao/v3/api-docs", exchange -> respond(exchange, 200,
                exchange.getRequestURI().getPath()));
        notificacao.start();
    }

    @AfterAll
    static void stopUpstreams() {
        escolar.stop(0);
        administrativa.stop(0);
        usuarios.stop(0);
        notificacao.stop(0);
    }

    @DynamicPropertySource
    static void gatewayUrls(DynamicPropertyRegistry registry) {
        registry.add("JWT_SECRET", () -> TestTokens.SECRET);
        registry.add("gateway.escolar-url", () -> url(escolar));
        registry.add("gateway.administrativa-url", () -> url(administrativa));
        registry.add("gateway.usuarios-url", () -> url(usuarios));
        registry.add("gateway.notificacao-url", () -> url(notificacao));
        registry.add("gateway.allowed-origin", () -> "http://localhost:5173");
        registry.add("gateway.sessao.validar", () -> false);
    }

    @Test
    void routesNestedBoletimPathAndQueryToEscolar() throws Exception {
        HttpResponse<String> response = request("/api/alunos/7/boletim?anoLetivo=2026", HttpRequest.Builder::GET);

        assertThat(response.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.body()).isEqualTo("/api/alunos/7/boletim?anoLetivo=2026");
    }

    @Test
    void routesEachReportToTheServiceThatOwnsTheData() throws Exception {
        for (String relatorio : new String[] {"desempenho", "ocupacao", "visao-geral"}) {
            assertThat(request("/api/relatorios/" + relatorio, HttpRequest.Builder::GET).body()).isEqualTo("escolar /api/relatorios/" + relatorio);
        }
        for (String relatorio : new String[] {"carga-horaria", "totais"}) {
            assertThat(request("/api/relatorios/" + relatorio, HttpRequest.Builder::GET).body()).isEqualTo("administrativa /api/relatorios/" + relatorio);
        }
    }

    @Test
    void routesCalendarAndClassScheduleToAdministrativa() throws Exception {
        HttpResponse<String> calendario = request("/api/calendario/eventos?inicio=2026-11-01&fim=2026-11-30",
                HttpRequest.Builder::GET);
        HttpResponse<String> grade = request("/api/turmas/3/horarios", HttpRequest.Builder::GET);

        assertThat(calendario.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(calendario.body()).isEqualTo("administrativa /api/calendario/eventos?inicio=2026-11-01&fim=2026-11-30");
        assertThat(grade.body()).isEqualTo("/api/turmas/3/horarios?null");
    }

    @Test
    void routesTurmaPathToAdministrativa() throws Exception {
        HttpResponse<String> response = request("/api/turmas?page=1", HttpRequest.Builder::GET);

        assertThat(response.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.body()).isEqualTo("/api/turmas?page=1");
    }

    @Test
    void routesLoginToUsuarios() throws Exception {
        HttpResponse<String> response = request("/api/auth/login", builder -> builder
                .POST(HttpRequest.BodyPublishers.ofString("{}")));

        assertThat(response.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.body()).isEqualTo("POST /api/auth/login");
    }

    /** notificacao-service identifies the recipient from the token, so it must receive the header as sent. */
    @Test
    void relaysTheAuthorizationHeaderToTheService() throws Exception {
        String authorization = TestTokens.bearer("ADMIN");
        HttpRequest request = HttpRequest.newBuilder(URI.create(url("/api/alunos/eco-authorization")))
                .header(HttpHeaders.AUTHORIZATION, authorization).GET().build();

        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.body()).isEqualTo(authorization);
    }

    @Test
    void routesNotificationsToNotificacaoWithTheTokenOfTheCaller() throws Exception {
        String authorization = TestTokens.bearer("ADMIN");
        for (String[] call : new String[][] {
                {"GET", "/api/notificacoes"},
                {"GET", "/api/notificacoes/nao-lidas/contagem"},
                {"PATCH", "/api/notificacoes/7/lida"},
                {"POST", "/api/notificacoes/lidas"}}) {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url(call[1])))
                    .header(HttpHeaders.AUTHORIZATION, authorization)
                    .method(call[0], HttpRequest.BodyPublishers.noBody()).build();

            HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode()).as(call[0] + " " + call[1]).isEqualTo(HttpStatus.OK.value());
            assertThat(response.body()).isEqualTo(call[0] + " " + call[1] + " " + authorization);
        }
    }

    @Test
    void routesNotificacaoSwaggerPrefixWithoutToken() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url("/notificacao/v3/api-docs"))).GET().build();

        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.body()).isEqualTo("/notificacao/v3/api-docs");
    }

    @Test
    void relaysConflictProblemDetailWithoutChangingStatus() throws Exception {
        HttpResponse<String> response = request("/api/matriculas/9/status", builder -> builder
                .method(HttpMethod.PATCH.name(), HttpRequest.BodyPublishers.ofString("{}")));

        assertThat(response.statusCode()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(response.headers().firstValue("Content-Type").orElse("")).contains("application/problem+json");
        assertThat(response.body()).contains("Transição inválida");
    }

    @Test
    void allowsConfiguredFrontendOriginAndRejectsAnother() throws Exception {
        HttpResponse<String> allowedResponse = preflight("http://localhost:5173");
        assertThat(allowedResponse.headers().firstValue("Access-Control-Allow-Origin").orElse(null))
                .isEqualTo("http://localhost:5173");

        HttpResponse<String> rejectedResponse = preflight("http://untrusted.test");
        assertThat(rejectedResponse.headers().firstValue("Access-Control-Allow-Origin").orElse(null)).isNull();
    }

    private String url(String path) {
        return "http://localhost:" + port + path;
    }

    private HttpResponse<String> preflight(String origin) throws Exception {
        return request("/api/alunos/7/boletim", builder -> builder.method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "GET"));
    }

    private HttpResponse<String> request(String path, java.util.function.Function<HttpRequest.Builder, HttpRequest.Builder> method)
            throws Exception {
        HttpRequest request = method.apply(HttpRequest.newBuilder(URI.create(url(path)))
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer("ADMIN"))).build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static HttpServer upstream() throws IOException {
        return HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    }

    private static String url(HttpServer server) {
        return "http://localhost:" + server.getAddress().getPort();
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        respond(exchange, status, body, "text/plain");
    }

    private static void respond(HttpExchange exchange, int status, String body, String contentType) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
