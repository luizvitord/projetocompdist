package com.distrischool.gestao_escolar.avaliacao;

import com.distrischool.gestao_escolar.EscolaFixture;
import com.distrischool.gestao_escolar.PostgresJpaTest;
import com.distrischool.gestao_escolar.avaliacao.NotasAvaliacaoRepository.LinhaNota;
import com.distrischool.gestao_escolar.matricula.StatusMatricula;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Notas de uma avaliação contra um PostgreSQL 17 real, com os dados do {@link EscolaFixture}. */
@Import(NotasAvaliacaoRepository.class)
class NotasAvaliacaoPostgresTest extends PostgresJpaTest {

    @Autowired
    private NotasAvaliacaoRepository repository;
    @Autowired
    private EntityManager em;
    @Autowired
    private JdbcTemplate jdbc;

    private EscolaFixture fixture;

    @BeforeEach
    void dados() {
        fixture = EscolaFixture.criar(em);
    }

    private long novoAlunoMatriculado(String nome, String numero, long turmaId, String status) {
        jdbc.update("INSERT INTO aluno (matricula, nome, data_nascimento) VALUES (?, ?, '2012-01-01')", numero, nome);
        Long alunoId = jdbc.queryForObject("SELECT id FROM aluno WHERE matricula = ?", Long.class, numero);
        jdbc.update("INSERT INTO matricula (aluno_id, turma_id, ano_letivo, status, data_matricula, data_encerramento) "
                        + "VALUES (?, ?, 2026, ?, '2026-02-01', CASE WHEN ? = 'ATIVA' THEN NULL ELSE DATE '2026-04-01' END)",
                alunoId, turmaId, status, status);
        return jdbc.queryForObject("SELECT id FROM matricula WHERE aluno_id = ?", Long.class, alunoId);
    }

    private long avaliacao(String descricao) {
        return jdbc.queryForObject("SELECT id FROM avaliacao WHERE descricao = ?", Long.class, descricao);
    }

    private void nota(long avaliacaoId, long matriculaId, String valor) {
        jdbc.update("INSERT INTO nota (avaliacao_id, matricula_id, valor) VALUES (?, ?, ?)", avaliacaoId, matriculaId, new BigDecimal(valor));
    }

    @Test
    void ativasComESemNotaEEncerradasSoQuandoTemNota() {
        long prova = avaliacao("Avaliação Teste");
        long joao = jdbc.queryForObject("SELECT id FROM matricula WHERE aluno_id = ?", Long.class, fixture.joao.getId());
        long bia = novoAlunoMatriculado("Bia", "2026000010", 1L, "TRANSFERIDA");
        novoAlunoMatriculado("Caio", "2026000011", 1L, "CANCELADA");
        novoAlunoMatriculado("Ádila", "2026000012", 1L, "ATIVA");
        nota(prova, joao, "7.5");
        nota(prova, bia, "6");
        // Nota de outra avaliação não aparece nesta
        nota(avaliacao("Trabalho de pesquisa"),
                jdbc.queryForObject("SELECT id FROM matricula WHERE aluno_id = ?", Long.class, fixture.ana.getId()), "9");

        List<LinhaNota> linhas = repository.notasDaAvaliacao(prova, 1L);

        assertThat(linhas).extracting(l -> l.alunoNome() + " " + l.statusMatricula() + " " + (l.valor() == null ? "pendente" : l.valor().toPlainString()))
                .containsExactly("Ádila ATIVA pendente", "Bia TRANSFERIDA 6.00", "João Conceição ATIVA 7.50");
        LinhaNota joaoLinha = linhas.getLast();
        assertThat(joaoLinha.matriculaAluno()).isEqualTo("2026000001");
        assertThat(joaoLinha.notaId()).isNotNull();
        assertThat(linhas.getFirst().notaId()).isNull();
        assertThat(linhas.get(1).statusMatricula()).isEqualTo(StatusMatricula.TRANSFERIDA);
    }

    @Test
    void matriculaConcluidaSemNotaFicaDeFora() {
        // Turma 3: só o Pedro, com a matrícula CONCLUIDA e sem nota na prova final
        assertThat(repository.notasDaAvaliacao(avaliacao("Prova final"), 3L)).isEmpty();
    }
}
