package com.distrischool.gestao_escolar.relatorio;

import com.distrischool.gestao_escolar.EscolaFixture;
import com.distrischool.gestao_escolar.PostgresJpaTest;
import com.distrischool.gestao_escolar.avaliacao.AvaliacaoRepository;
import com.distrischool.gestao_escolar.avaliacao.CalculoMedias;
import com.distrischool.gestao_escolar.avaliacao.NotaRepository;
import com.distrischool.gestao_escolar.avaliacao.RelatorioDesempenhoService;
import com.distrischool.gestao_escolar.avaliacao.RelatorioDesempenhoService.DesempenhoDisciplina;
import com.distrischool.gestao_escolar.frequencia.CalculoFrequencia;
import com.distrischool.gestao_escolar.frequencia.RegistroFrequenciaRepository;
import com.distrischool.gestao_escolar.matricula.MatriculaRepository;
import com.distrischool.gestao_escolar.turma.TurmaReplicaRepository;
import com.distrischool.gestao_escolar.turma.TurmaReplicaService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Agregações dos relatórios contra um PostgreSQL 17 real, com os dados do {@link EscolaFixture}
 * (turma 1 = 9A-2026 com João, turma 2 = 1EM-2026 com Ana, turma 3 = 9A-2025 com Pedro).
 */
@Import(RelatoriosRepository.class)
class RelatoriosPostgresTest extends PostgresJpaTest {

    @Autowired
    private RelatoriosRepository repository;
    @Autowired
    private EntityManager em;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TurmaReplicaRepository turmaReplicaRepository;
    @Autowired
    private MatriculaRepository matriculaRepository;
    @Autowired
    private AvaliacaoRepository avaliacaoRepository;
    @Autowired
    private NotaRepository notaRepository;
    @Autowired
    private RegistroFrequenciaRepository registroFrequenciaRepository;

    private EscolaFixture fixture;

    @BeforeEach
    void dados() {
        fixture = EscolaFixture.criar(em);
    }

    private long matricula(Long alunoId, long turmaId) {
        return jdbc.queryForObject("SELECT id FROM matricula WHERE aluno_id = ? AND turma_id = ?", Long.class, alunoId, turmaId);
    }

    private long novoAlunoMatriculado(String nome, String numero, long turmaId, String status) {
        jdbc.update("INSERT INTO aluno (matricula, nome, data_nascimento) VALUES (?, ?, '2012-01-01')", numero, nome);
        Long alunoId = jdbc.queryForObject("SELECT id FROM aluno WHERE matricula = ?", Long.class, numero);
        jdbc.update("INSERT INTO matricula (aluno_id, turma_id, ano_letivo, status, data_matricula, data_encerramento) "
                        + "VALUES (?, ?, 2026, ?, '2026-02-01', CASE WHEN ? = 'CONCLUIDA' THEN DATE '2026-12-15' END)",
                alunoId, turmaId, status, status);
        return matricula(alunoId, turmaId);
    }

    private long avaliacao(String descricao, long turmaId, long disciplinaId, int bimestre) {
        return jdbc.queryForObject("SELECT id FROM avaliacao WHERE descricao = ? AND turma_id = ? AND disciplina_id = ? AND bimestre = ?",
                Long.class, descricao, turmaId, disciplinaId, bimestre);
    }

    private void nota(long avaliacaoId, long matriculaId, String valor) {
        jdbc.update("INSERT INTO nota (avaliacao_id, matricula_id, valor) VALUES (?, ?, ?)", avaliacaoId, matriculaId, new BigDecimal(valor));
    }

    @Test
    void ocupacaoContaSoAsMatriculasAtivasDasTurmasDoAno() {
        novoAlunoMatriculado("Bia", "2026000010", 1L, "ATIVA");
        novoAlunoMatriculado("Caio", "2026000011", 1L, "TRANCADA");

        List<RelatoriosRepository.OcupacaoTurma> turmas = repository.ocupacao(2026);

        assertThat(turmas).extracting(t -> t.codigo() + " " + t.capacidade() + " " + t.matriculados())
                .containsExactly("1EM-2026 30 1", "9A-2026 30 2");
    }

    @Test
    void visaoGeralAgregaFrequenciaENotasDoAno() {
        long joao = matricula(fixture.joao.getId(), 1L);
        // Duas chamadas de Matemática na 9A-2026: uma presença e uma falta do João
        jdbc.update("INSERT INTO chamada (turma_id, disciplina_id, data) VALUES (1, 3, '2026-03-02'), (1, 3, '2026-03-03')");
        jdbc.update("INSERT INTO registro_frequencia (chamada_id, matricula_id, status) "
                + "SELECT id, ?, CASE WHEN data = '2026-03-02' THEN 'PRESENTE' ELSE 'FALTA' END FROM chamada", joao);
        // Nota 8 de 10 e nota 3 de 5 (= 6 de 10): média geral 7
        long avaliacao = avaliacao("Avaliação Teste", 1L, 3L, 1);
        nota(avaliacao, joao, "8");
        jdbc.update("UPDATE avaliacao SET nota_maxima = 5 WHERE id = ?", avaliacao(("Trabalho de pesquisa"), 2L, 4L, 2));
        nota(avaliacao("Trabalho de pesquisa", 2L, 4L, 2), matricula(fixture.ana.getId(), 2L), "3");
        // Nota de 2025 não entra
        nota(avaliacao("Prova final", 3L, 3L, 4), matricula(fixture.pedro.getId(), 3L), "1");

        RelatoriosRepository.Totais totais = repository.totais(2026);

        assertThat(totais.alunos()).isEqualTo(3);
        assertThat(totais.turmas()).isEqualTo(2);
        assertThat(totais.matriculasAtivas()).isEqualTo(2);
        assertThat(totais.frequenciaMedia()).isEqualByComparingTo("50.00");
        assertThat(totais.mediaGeral()).isEqualByComparingTo("7.00");
        assertThat(repository.totais(2024).frequenciaMedia()).isNull();
    }

    @Test
    void desempenhoUsaAsMediasDoBoletimEClassificaAprovadosRecuperacaoEReprovados() {
        long joao = matricula(fixture.joao.getId(), 1L);
        long bia = novoAlunoMatriculado("Bia", "2026000010", 1L, "ATIVA");
        long caio = novoAlunoMatriculado("Caio", "2026000011", 1L, "CONCLUIDA");
        novoAlunoMatriculado("Duda", "2026000012", 1L, "ATIVA");
        long avaliacao = avaliacao("Avaliação Teste", 1L, 3L, 1);
        nota(avaliacao, joao, "9");
        nota(avaliacao, bia, "4.5");
        nota(avaliacao, caio, "5");

        TurmaReplicaService replica = mock(TurmaReplicaService.class);
        when(replica.obter(1L)).thenAnswer(inv -> turmaReplicaRepository.findById(1L).orElseThrow());
        RelatorioDesempenhoService service = new RelatorioDesempenhoService(replica, matriculaRepository, avaliacaoRepository,
                notaRepository, registroFrequenciaRepository, new CalculoMedias(new BigDecimal("6.0")),
                new CalculoFrequencia(new BigDecimal("75")));

        DesempenhoDisciplina matematica = service.gerar(1L, null).disciplinas().getFirst();

        assertThat(matematica.codigo()).isEqualTo("MAT");
        assertThat(matematica.alunos()).isEqualTo(4);
        assertThat(matematica.comMedia()).isEqualTo(3);
        assertThat(matematica.mediaTurma()).isEqualByComparingTo("6.17");
        assertThat(matematica.maiorMedia()).isEqualByComparingTo("9.00");
        assertThat(matematica.menorMedia()).isEqualByComparingTo("4.50");
        // João (9, em curso) aprovado; Bia (4,5, em curso) em recuperação; Caio (5, concluída) reprovado; Duda sem notas
        assertThat(List.of(matematica.aprovados(), matematica.emRecuperacao(), matematica.reprovados(), matematica.semNotas()))
                .containsExactly(1, 1, 1, 1);
    }
}
