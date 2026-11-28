package com.distrischool.usuarios.senha;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface TokenAcessoRepository extends JpaRepository<TokenAcesso, Long> {

    /**
     * Busca o token bloqueando a linha até o fim da transação: dois pedidos simultâneos com o mesmo
     * link não conseguem usá-lo duas vezes (o segundo espera e encontra {@code usado_em} preenchido).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TokenAcesso> findByTokenHashAndTipo(String tokenHash, TipoToken tipo);

    /** Marca como usados os tokens ainda disponíveis do usuário; devolve quantos foram invalidados. */
    @Modifying(flushAutomatically = true)
    @Query("""
            update TokenAcesso t set t.usadoEm = :agora
             where t.usuario.id = :usuarioId and t.tipo = :tipo and t.usadoEm is null
            """)
    int invalidarDisponiveis(@Param("usuarioId") Long usuarioId, @Param("tipo") TipoToken tipo,
                             @Param("agora") Instant agora);
}
