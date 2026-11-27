package com.distrischool.usuarios.senha;

import com.distrischool.usuarios.event.PasswordResetRequestedEvent;
import com.distrischool.usuarios.usuario.Perfil;
import com.distrischool.usuarios.usuario.Usuario;
import com.distrischool.usuarios.usuario.UsuarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Recuperação de senha sem Spring: repositórios simulados e relógio fixo. */
class RecuperacaoSenhaServiceTest {

    private static final Instant AGORA = Instant.parse("2026-11-27T12:00:00Z");

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);
    private UsuarioRepository usuarioRepository;
    private TokenAcessoRepository tokenRepository;
    private ApplicationEventPublisher eventPublisher;
    private RecuperacaoSenhaService service;

    @BeforeEach
    void preparar() {
        usuarioRepository = mock(UsuarioRepository.class);
        tokenRepository = mock(TokenAcessoRepository.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        service = new RecuperacaoSenhaService(usuarioRepository, tokenRepository, new GeradorToken(), passwordEncoder,
                eventPublisher, new RedefinicaoSenhaProperties(Duration.ofMinutes(30), "http://portal.test/"),
                Clock.fixed(AGORA, ZoneOffset.UTC));
        when(tokenRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private static Usuario usuario(boolean ativo) {
        Usuario usuario = new Usuario();
        usuario.setId(12L);
        usuario.setNome("Ana Souza");
        usuario.setEmail("ana@escola.test");
        usuario.setSenhaHash("hash-antigo");
        usuario.setPerfil(Perfil.RESPONSAVEL);
        usuario.setAtivo(ativo);
        return usuario;
    }

    private static TokenAcesso token(Usuario usuario, Instant expiraEm, Instant usadoEm) {
        TokenAcesso token = new TokenAcesso();
        token.setUsuario(usuario);
        token.setTipo(TipoToken.REDEFINICAO_SENHA);
        token.setExpiraEm(expiraEm);
        token.setUsadoEm(usadoEm);
        return token;
    }

    // --- pedido de redefinição ---

    @Test
    void usuarioAtivoRecebeTokenNovoComValidadeDe30Minutos() {
        when(usuarioRepository.travarPorEmail("ana@escola.test")).thenReturn(Optional.of(usuario(true)));

        service.solicitar("  ana@escola.test ");

        ArgumentCaptor<TokenAcesso> salvo = ArgumentCaptor.forClass(TokenAcesso.class);
        verify(tokenRepository).save(salvo.capture());
        ArgumentCaptor<PasswordResetRequestedEvent> evento = ArgumentCaptor.forClass(PasswordResetRequestedEvent.class);
        verify(eventPublisher).publishEvent(evento.capture());

        PasswordResetRequestedEvent publicado = evento.getValue();
        assertThat(publicado.eventId()).isNotNull();
        assertThat(publicado.occurredAt()).isEqualTo(AGORA);
        assertThat(publicado.usuarioId()).isEqualTo(12L);
        assertThat(publicado.nome()).isEqualTo("Ana Souza");
        assertThat(publicado.email()).isEqualTo("ana@escola.test");
        assertThat(publicado.expiraEm()).isEqualTo(AGORA.plus(Duration.ofMinutes(30)));
        // Barra final da URL do portal removida
        assertThat(publicado.linkRedefinicao()).startsWith("http://portal.test/redefinir-senha?token=");

        String tokenDoLink = publicado.linkRedefinicao().substring(publicado.linkRedefinicao().indexOf("token=") + 6);
        TokenAcesso token = salvo.getValue();
        assertThat(token.getTipo()).isEqualTo(TipoToken.REDEFINICAO_SENHA);
        assertThat(token.getExpiraEm()).isEqualTo(publicado.expiraEm());
        assertThat(token.getUsadoEm()).isNull();
        // O banco guarda só o hash, nunca o token do link
        assertThat(token.getTokenHash()).isEqualTo(GeradorToken.hash(tokenDoLink)).isNotEqualTo(tokenDoLink);
    }

    @Test
    void novoPedidoInvalidaOsTokensAnterioresAindaNaoUsados() {
        when(usuarioRepository.travarPorEmail("ana@escola.test")).thenReturn(Optional.of(usuario(true)));

        service.solicitar("ana@escola.test");

        verify(tokenRepository).invalidarDisponiveis(12L, TipoToken.REDEFINICAO_SENHA, AGORA);
    }

    @Test
    void emailInexistenteNaoGeraTokenNemEvento() {
        when(usuarioRepository.travarPorEmail(anyString())).thenReturn(Optional.empty());

        service.solicitar("ninguem@escola.test");

        verify(tokenRepository, never()).save(any());
        verify(tokenRepository, never()).invalidarDisponiveis(anyLong(), any(), any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void usuarioDesativadoNaoGeraTokenNemEvento() {
        when(usuarioRepository.travarPorEmail("ana@escola.test")).thenReturn(Optional.of(usuario(false)));

        service.solicitar("ana@escola.test");

        verify(tokenRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    // --- redefinição com o link ---

    @Test
    void tokenValidoTrocaASenhaMarcaOTokenComoUsadoEDerrubaAsSessoes() {
        Usuario usuario = usuario(true);
        TokenAcesso token = token(usuario, AGORA.plusSeconds(60), null);
        when(tokenRepository.findByTokenHashAndTipo(GeradorToken.hash("token-do-link"), TipoToken.REDEFINICAO_SENHA))
                .thenReturn(Optional.of(token));

        service.redefinir("token-do-link", "nova-senha");

        assertThat(passwordEncoder.matches("nova-senha", usuario.getSenhaHash())).isTrue();
        assertThat(usuario.getVersaoSessao()).isEqualTo(2);
        assertThat(token.getUsadoEm()).isEqualTo(AGORA);
    }

    @Test
    void tokenInexistenteELinkInvalido() {
        when(tokenRepository.findByTokenHashAndTipo(anyString(), eq(TipoToken.REDEFINICAO_SENHA)))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.redefinir("nao-existe", "nova-senha"))
                .isInstanceOf(LinkInvalidoException.class)
                .hasMessage("Link inválido ou expirado");
    }

    @Test
    void tokenVencidoELinkInvalidoEASenhaNaoMuda() {
        Usuario usuario = usuario(true);
        // Vence exatamente agora: já não vale
        when(tokenRepository.findByTokenHashAndTipo(anyString(), eq(TipoToken.REDEFINICAO_SENHA)))
                .thenReturn(Optional.of(token(usuario, AGORA, null)));

        assertThatThrownBy(() -> service.redefinir("token-do-link", "nova-senha"))
                .isInstanceOf(LinkInvalidoException.class);
        assertThat(usuario.getSenhaHash()).isEqualTo("hash-antigo");
        assertThat(usuario.getVersaoSessao()).isEqualTo(1);
    }

    @Test
    void tokenJaUsadoELinkInvalido() {
        Usuario usuario = usuario(true);
        when(tokenRepository.findByTokenHashAndTipo(anyString(), eq(TipoToken.REDEFINICAO_SENHA)))
                .thenReturn(Optional.of(token(usuario, AGORA.plusSeconds(600), AGORA.minusSeconds(5))));

        assertThatThrownBy(() -> service.redefinir("token-do-link", "nova-senha"))
                .isInstanceOf(LinkInvalidoException.class);
        assertThat(usuario.getSenhaHash()).isEqualTo("hash-antigo");
    }

    @Test
    void tokenDeUsuarioDesativadoELinkInvalido() {
        Usuario usuario = usuario(false);
        TokenAcesso token = token(usuario, AGORA.plusSeconds(600), null);
        when(tokenRepository.findByTokenHashAndTipo(anyString(), eq(TipoToken.REDEFINICAO_SENHA)))
                .thenReturn(Optional.of(token));

        assertThatThrownBy(() -> service.redefinir("token-do-link", "nova-senha"))
                .isInstanceOf(LinkInvalidoException.class);
        assertThat(usuario.getSenhaHash()).isEqualTo("hash-antigo");
        assertThat(token.getUsadoEm()).isNull();
    }
}
