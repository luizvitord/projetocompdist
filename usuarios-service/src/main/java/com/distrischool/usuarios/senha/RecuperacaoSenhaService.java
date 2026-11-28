package com.distrischool.usuarios.senha;

import com.distrischool.usuarios.event.PasswordResetRequestedEvent;
import com.distrischool.usuarios.usuario.Usuario;
import com.distrischool.usuarios.usuario.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Recuperação de senha pelo próprio usuário, com um link de uso único enviado por e-mail.
 * <p>
 * O pedido nunca revela se o e-mail está cadastrado: a resposta é a mesma nos dois casos e o
 * e-mail só é enviado para um usuário ativo. Os logs trazem só o id do usuário, nunca o e-mail
 * nem o token.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecuperacaoSenhaService {

    public static final String MENSAGEM_SOLICITACAO =
            "Se o e-mail estiver cadastrado, você receberá um link para redefinir a senha.";

    private final UsuarioRepository usuarioRepository;
    private final TokenAcessoRepository tokenRepository;
    private final GeradorToken geradorToken;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;
    private final RedefinicaoSenhaProperties properties;
    private final Clock clock;

    /**
     * Para um usuário ativo: invalida os links anteriores ainda não usados, grava o hash de um
     * token novo e publica {@code password.reset.requested} (pela outbox, na mesma transação).
     * A linha do usuário fica bloqueada até o commit, então dois pedidos simultâneos não deixam
     * dois links válidos.
     */
    @Transactional
    public void solicitar(String email) {
        usuarioRepository.travarPorEmail(email.trim())
                .filter(Usuario::isAtivo)
                .ifPresentOrElse(this::emitirLink,
                        () -> log.debug("Redefinição de senha pedida para um e-mail sem usuário ativo"));
    }

    private void emitirLink(Usuario usuario) {
        Instant agora = clock.instant();
        int invalidados = tokenRepository.invalidarDisponiveis(usuario.getId(), TipoToken.REDEFINICAO_SENHA, agora);

        GeradorToken.TokenGerado gerado = geradorToken.gerar();
        TokenAcesso token = new TokenAcesso();
        token.setUsuario(usuario);
        token.setTipo(TipoToken.REDEFINICAO_SENHA);
        token.setTokenHash(gerado.hash());
        token.setExpiraEm(agora.plus(properties.validade()));
        tokenRepository.save(token);

        // O token em base64url não precisa de escape na URL
        String link = properties.frontendUrl() + "/redefinir-senha?token=" + gerado.token();
        eventPublisher.publishEvent(new PasswordResetRequestedEvent(UUID.randomUUID(), agora, usuario.getId(),
                usuario.getNome(), usuario.getEmail(), link, token.getExpiraEm()));
        log.info("Link de redefinição de senha emitido para o usuário {} ({} links anteriores invalidados)",
                usuario.getId(), invalidados);
    }

    /**
     * Troca a senha com um link válido, numa só transação: grava o novo hash, marca o token como
     * usado e invalida as sessões abertas do usuário (o gateway passa a recusar os JWT antigos).
     *
     * @throws LinkInvalidoException token inexistente, vencido, já usado ou de usuário desativado
     */
    @Transactional
    public void redefinir(String token, String novaSenha) {
        Instant agora = clock.instant();
        TokenAcesso tokenAcesso = tokenRepository
                .findByTokenHashAndTipo(GeradorToken.hash(token), TipoToken.REDEFINICAO_SENHA)
                .filter(t -> t.valido(agora))
                .orElseThrow(LinkInvalidoException::new);
        Usuario usuario = tokenAcesso.getUsuario();
        if (!usuario.isAtivo()) {
            throw new LinkInvalidoException();
        }
        usuario.setSenhaHash(passwordEncoder.encode(novaSenha));
        usuario.invalidarSessoesExistentes();
        tokenAcesso.setUsadoEm(agora);
        log.info("Senha redefinida pelo link de recuperação para o usuário {}", usuario.getId());
    }
}
