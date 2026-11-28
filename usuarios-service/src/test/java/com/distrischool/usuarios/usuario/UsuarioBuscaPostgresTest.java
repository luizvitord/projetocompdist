package com.distrischool.usuarios.usuario;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Busca de usuários contra um PostgreSQL 17 real (Testcontainers), com o schema criado pelas
 * migrations do Flyway (V1 e V2). Os testes com repositório simulado não pegam erros da SQL gerada,
 * como o antigo {@code lower(bytea)} causado por parâmetro nulo em {@code :busca is null}.
 * Sem Docker, a classe é pulada.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
class UsuarioBuscaPostgresTest {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17");

    static {
        POSTGRES.start();
    }

    @Autowired
    private UsuarioRepository repository;

    private UsuarioService service;

    @BeforeEach
    void dados() {
        service = new UsuarioService(repository, new BCryptPasswordEncoder(4));
        // A V1 já cria o administrador "Coordenação" (coordenacao@distrischool.com)
        salvar("Ana Souza", "ana.souza@escola.test", Perfil.PROFESSOR, 7L, true);
        salvar("Bruno Lima", "bruno@familia.test", Perfil.RESPONSAVEL, 12L, true);
        salvar("Carla Dias", "carla.dias@escola.test", Perfil.ALUNO, 12L, true);
        salvar("Daniel Souza", "daniel@escola.test", Perfil.PROFESSOR, 8L, false);
    }

    private void salvar(String nome, String email, Perfil perfil, Long referenciaId, boolean ativo) {
        Usuario usuario = new Usuario();
        usuario.setNome(nome);
        usuario.setEmail(email);
        usuario.setSenhaHash("hash-de-teste");
        usuario.setPerfil(perfil);
        usuario.setReferenciaId(referenciaId);
        usuario.setAtivo(ativo);
        repository.save(usuario);
    }

    private List<String> nomes(Perfil perfil, boolean ativo, String busca) {
        Page<UsuarioResponse> pagina = service.buscar(perfil, ativo, busca,
                PageRequest.of(0, 20, Sort.by("nome")));
        return pagina.map(UsuarioResponse::nome).getContent();
    }

    @Test
    void semFiltrosListaOsAtivosOrdenadosPorNome() {
        assertThat(nomes(null, true, null))
                .containsExactly("Ana Souza", "Bruno Lima", "Carla Dias", "Coordenação");
        assertThat(nomes(null, true, "   ")).hasSize(4);
    }

    @Test
    void somentePerfil() {
        assertThat(nomes(Perfil.PROFESSOR, true, null)).containsExactly("Ana Souza");
        assertThat(nomes(Perfil.ADMIN, true, null)).containsExactly("Coordenação");
    }

    @Test
    void somenteBuscaPorNomeOuEmailSemDiferenciarMaiusculas() {
        assertThat(nomes(null, true, "SOUZA")).containsExactly("Ana Souza");
        assertThat(nomes(null, true, "coord")).containsExactly("Coordenação");
        assertThat(nomes(null, true, "FAMILIA.TEST")).containsExactly("Bruno Lima");
        assertThat(nomes(null, true, "Escola.Test")).containsExactly("Ana Souza", "Carla Dias");
    }

    @Test
    void buscaTrataCuringasDigitadosComoTexto() {
        assertThat(nomes(null, true, "%")).isEmpty();
        assertThat(nomes(null, true, "_")).isEmpty();
    }

    @Test
    void perfilEBusca() {
        assertThat(nomes(Perfil.ALUNO, true, "escola.test")).containsExactly("Carla Dias");
        assertThat(nomes(Perfil.PROFESSOR, true, "carla")).isEmpty();
    }

    @Test
    void inativos() {
        assertThat(nomes(null, false, null)).containsExactly("Daniel Souza");
        assertThat(nomes(Perfil.PROFESSOR, false, "souza")).containsExactly("Daniel Souza");
        assertThat(nomes(null, false, "ana")).isEmpty();
    }

    @Test
    void paginacao() {
        Page<UsuarioResponse> pagina = service.buscar(null, true, null, PageRequest.of(1, 3, Sort.by("nome")));
        assertThat(pagina.getTotalElements()).isEqualTo(4);
        assertThat(pagina.map(UsuarioResponse::nome).getContent()).containsExactly("Coordenação");
    }
}
