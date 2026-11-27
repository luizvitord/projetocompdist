package com.distrischool.usuarios.senha;

import com.distrischool.usuarios.event.KafkaEventPublisher;
import com.distrischool.usuarios.event.KafkaTopics;
import com.distrischool.usuarios.event.OutboxEvento;
import com.distrischool.usuarios.event.OutboxRepository;
import com.distrischool.usuarios.event.PasswordResetRequestedEvent;
import com.distrischool.usuarios.usuario.Perfil;
import com.distrischool.usuarios.usuario.Usuario;
import com.distrischool.usuarios.usuario.UsuarioRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Recuperação de senha contra um PostgreSQL 17 real (Testcontainers), com o schema das migrations
 * (V1 a V3) validado pelo Hibernate: repositório de tokens, bloqueio do usuário, invalidação dos
 * links anteriores e o evento gravado na outbox na mesma transação. Sem Docker, a classe é pulada.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
class RecuperacaoSenhaPostgresTest {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    static {
        POSTGRES.start();
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private UsuarioRepository usuarioRepository;
    @Autowired
    private TokenAcessoRepository tokenRepository;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;
    private OutboxRepository outbox;
    private RecuperacaoSenhaService service;
    private Usuario usuario;

    @BeforeEach
    void preparar() {
        jdbc = new JdbcTemplate(dataSource);
        outbox = new OutboxRepository(jdbc);
        ProducerFactory<?, ?> producerFactory = mock(ProducerFactory.class);
        when(producerFactory.getConfigurationProperties()).thenReturn(Map.of("spring.json.add.type.headers", "false"));
        KafkaEventPublisher publisher = new KafkaEventPublisher(outbox, producerFactory);

        service = new RecuperacaoSenhaService(usuarioRepository, tokenRepository, new GeradorToken(),
                new BCryptPasswordEncoder(4),
                evento -> publisher.on((PasswordResetRequestedEvent) evento),
                new RedefinicaoSenhaProperties(Duration.ofMinutes(30), "http://localhost:5173"),
                Clock.systemUTC());

        usuario = new Usuario();
        usuario.setNome("Ana Souza");
        usuario.setEmail("ana.souza@escola.test");
        usuario.setSenhaHash(new BCryptPasswordEncoder(4).encode("senha-antiga"));
        usuario.setPerfil(Perfil.RESPONSAVEL);
        usuario.setReferenciaId(12L);
        usuario = usuarioRepository.saveAndFlush(usuario);
    }

    private List<OutboxEvento> eventosNaOutbox() {
        return outbox.bloquearPendentes(100).stream()
                .filter(e -> e.topico().equals(KafkaTopics.PASSWORD_RESET_REQUESTED))
                .toList();
    }

    private static String tokenDoLink(JsonNode payload) {
        String link = payload.get("linkRedefinicao").asString();
        return link.substring(link.indexOf("token=") + "token=".length());
    }

    @Test
    void pedidoGravaOHashDoTokenEOEventoNaOutboxNaMesmaTransacao() {
        service.solicitar("ANA.SOUZA@escola.test");

        List<OutboxEvento> eventos = eventosNaOutbox();
        assertThat(eventos).hasSize(1);
        assertThat(eventos.getFirst().chave()).isEqualTo(String.valueOf(usuario.getId()));
        JsonNode payload = JSON.readTree(eventos.getFirst().payload());
        assertThat(payload.propertyNames()).containsExactlyInAnyOrder(
                "eventId", "occurredAt", "usuarioId", "nome", "email", "linkRedefinicao", "expiraEm");
        assertThat(payload.get("usuarioId").asLong()).isEqualTo(usuario.getId());
        assertThat(payload.get("linkRedefinicao").asString()).startsWith("http://localhost:5173/redefinir-senha?token=");

        String token = tokenDoLink(payload);
        String hashGravado = jdbc.queryForObject(
                "SELECT token_hash FROM token_acesso WHERE usuario_id = ?", String.class, usuario.getId());
        // O token do link não está no banco; só o hash dele
        assertThat(hashGravado).isEqualTo(GeradorToken.hash(token)).doesNotContain(token);
        Instant expiraEm = Instant.parse(payload.get("expiraEm").asString());
        assertThat(expiraEm).isCloseTo(Instant.now().plus(Duration.ofMinutes(30)), within(1, ChronoUnit.MINUTES));
    }

    @Test
    void novoPedidoDeixaSoOUltimoLinkValido() {
        service.solicitar(usuario.getEmail());
        service.solicitar(usuario.getEmail());

        List<OutboxEvento> eventos = eventosNaOutbox();
        assertThat(eventos).hasSize(2);
        String primeiro = tokenDoLink(JSON.readTree(eventos.get(0).payload()));
        String segundo = tokenDoLink(JSON.readTree(eventos.get(1).payload()));
        Integer disponiveis = jdbc.queryForObject(
                "SELECT count(*) FROM token_acesso WHERE usuario_id = ? AND usado_em IS NULL", Integer.class, usuario.getId());
        assertThat(disponiveis).isEqualTo(1);

        entityManager.clear();
        assertThatThrownBy(() -> service.redefinir(primeiro, "senha-nova")).isInstanceOf(LinkInvalidoException.class);
        service.redefinir(segundo, "senha-nova");
    }

    @Test
    void emailInexistenteNaoGravaNada() {
        service.solicitar("ninguem@escola.test");

        assertThat(eventosNaOutbox()).isEmpty();
        assertThat(tokenRepository.count()).isZero();
    }

    @Test
    void redefinicaoTrocaASenhaDerrubaAsSessoesEOTokenNaoServeDeNovo() {
        service.solicitar(usuario.getEmail());
        String token = tokenDoLink(JSON.readTree(eventosNaOutbox().getFirst().payload()));

        service.redefinir(token, "senha-nova");
        entityManager.flush();
        entityManager.clear();

        Usuario atualizado = usuarioRepository.findById(usuario.getId()).orElseThrow();
        assertThat(new BCryptPasswordEncoder().matches("senha-nova", atualizado.getSenhaHash())).isTrue();
        assertThat(atualizado.getVersaoSessao()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT usado_em IS NOT NULL FROM token_acesso WHERE usuario_id = ?",
                Boolean.class, usuario.getId())).isTrue();

        assertThatThrownBy(() -> service.redefinir(token, "outra-senha")).isInstanceOf(LinkInvalidoException.class);
    }

    @Test
    void tokenVencidoNoBancoNaoServe() {
        service.solicitar(usuario.getEmail());
        String token = tokenDoLink(JSON.readTree(eventosNaOutbox().getFirst().payload()));
        // Horario da JVM, o mesmo que o servico usa: o relogio do container pode estar adiantado
        jdbc.update("UPDATE token_acesso SET expira_em = ? WHERE usuario_id = ?",
                java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).minusSeconds(1), usuario.getId());
        entityManager.clear();

        assertThatThrownBy(() -> service.redefinir(token, "senha-nova")).isInstanceOf(LinkInvalidoException.class);
    }

    @Test
    void hashDoTokenEUnico() {
        jdbc.update("INSERT INTO token_acesso (usuario_id, tipo, token_hash, expira_em) VALUES (?, 'REDEFINICAO_SENHA', ?, now() + interval '30 minutes')",
                usuario.getId(), "a".repeat(64));

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO token_acesso (usuario_id, tipo, token_hash, expira_em) VALUES (?, 'REDEFINICAO_SENHA', ?, now() + interval '30 minutes')",
                usuario.getId(), "a".repeat(64)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void tipoForaDaListaERecusadoPeloBanco() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO token_acesso (usuario_id, tipo, token_hash, expira_em) VALUES (?, 'OUTRO', ?, now())",
                usuario.getId(), "b".repeat(64)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void outboxMarcaPublicadoEContaPendentes() {
        service.solicitar(usuario.getEmail());
        OutboxEvento evento = eventosNaOutbox().getFirst();
        assertThat(outbox.contarPendentes()).isEqualTo(1);

        outbox.marcarPublicado(evento.id());

        assertThat(outbox.contarPendentes()).isZero();
        assertThat(outbox.apagarPublicadosAntesDe(Instant.now().plusSeconds(60))).isEqualTo(1);
    }
}
