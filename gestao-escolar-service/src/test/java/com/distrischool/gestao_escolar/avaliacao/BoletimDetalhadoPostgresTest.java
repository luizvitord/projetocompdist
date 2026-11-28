package com.distrischool.gestao_escolar.avaliacao;

import com.distrischool.gestao_escolar.EscolaFixture;
import com.distrischool.gestao_escolar.PostgresJpaTest;
import com.distrischool.gestao_escolar.aluno.AlunoService;
import com.distrischool.gestao_escolar.avaliacao.BoletimDetalhadoRepository.LinhaAvaliacao;
import com.distrischool.gestao_escolar.avaliacao.BoletimDetalhadoService.BoletimDetalhadoResponse;
import com.distrischool.gestao_escolar.avaliacao.BoletimDetalhadoService.Bimestre;
import com.distrischool.gestao_escolar.common.RecursoNaoEncontradoException;
import com.distrischool.gestao_escolar.matricula.MatriculaRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * Boletim detalhado contra um PostgreSQL 17 real, com os dados do {@link EscolaFixture} (turma 1 =
 * 9A-2026 com Matemática, turma 2 = 1EM-2026 com História, turma 3 = 9A-2025).
 */
@Import(BoletimDetalhadoRepository.class)
class BoletimDetalhadoPostgresTest extends PostgresJpaTest {

    @Autowired
    private BoletimDetalhadoRepository repository;
    @Autowired
    private MatriculaRepository matriculaRepository;
    @Autowired
    private EntityManager em;
    @Autowired
    private JdbcTemplate jdbc;

    private EscolaFixture fixture;
    private BoletimDetalhadoService service;

    @BeforeEach
    void dados() {
        fixture = EscolaFixture.criar(em);
        service = new BoletimDetalhadoService(mock(AlunoService.class), matriculaRepository, repository);
    }

    private long matriculaDoJoao() {
        return jdbc.queryForObject("SELECT id FROM matricula WHERE aluno_id = ?", Long.class, fixture.joao.getId());
    }

    private long avaliacao(long turmaId, long disciplinaId, int bimestre, String tipo, String descricao, String data, String peso, String maxima) {
        jdbc.update("INSERT INTO avaliacao (turma_id, disciplina_id, bimestre, tipo, descricao, peso, nota_maxima, data) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS DATE))",
                turmaId, disciplinaId, bimestre, tipo, descricao, new BigDecimal(peso), new BigDecimal(maxima), data);
        return jdbc.queryForObject("SELECT id FROM avaliacao WHERE descricao = ?", Long.class, descricao);
    }

    private long avaliacaoDaFixture(String descricao) {
        return jdbc.queryForObject("SELECT id FROM avaliacao WHERE descricao = ?", Long.class, descricao);
    }

    private void nota(long avaliacaoId, long matriculaId, String valor) {
        jdbc.update("INSERT INTO nota (avaliacao_id, matricula_id, valor) VALUES (?, ?, ?)", avaliacaoId, matriculaId, new BigDecimal(valor));
    }

    @Test
    void cadaAvaliacaoDoAnoComANotaOuPendenteEAsContagensPorBimestre() {
        long joao = matriculaDoJoao();
        nota(avaliacaoDaFixture("Avaliação Teste"), joao, "8");
        long trabalho = avaliacao(1, 3, 1, "TRABALHO", "Trabalho em grupo", "2026-03-20", "2", "5");
        avaliacao(1, 3, 2, "PROVA", "Prova do 2º bimestre", "2026-05-10", "1", "10");
        nota(trabalho, joao, "4.5");
        // O trabalho de História é de outra turma e a prova final, de 2025: não entram
        avaliacao(1, 3, 3, "ATIVIDADE", "Atividade 3", "2026-08-10", "1", "10");

        List<LinhaAvaliacao> linhas = repository.avaliacoesDoAluno(fixture.joao.getId(), 2026);

        assertThat(linhas).extracting(l -> l.bimestre() + " " + l.descricao() + " " + (l.valor() == null ? "pendente" : l.valor().toPlainString()))
                .containsExactly("1 Avaliação Teste 8.00", "1 Trabalho em grupo 4.50", "2 Prova do 2º bimestre pendente", "3 Atividade 3 pendente");
        LinhaAvaliacao primeira = linhas.getFirst();
        assertThat(primeira.disciplinaCodigo()).isEqualTo("MAT");
        assertThat(primeira.disciplinaNome()).isEqualTo("Matemática");
        assertThat(primeira.turmaCodigo()).isEqualTo("9A-2026");
        assertThat(primeira.avaliacoesNoBimestre()).isEqualTo(2);
        assertThat(primeira.lancadasNoBimestre()).isEqualTo(2);
        assertThat(linhas.get(1).tipo()).isEqualTo(TipoAvaliacao.TRABALHO);
        assertThat(linhas.get(1).peso()).isEqualByComparingTo("2");
        assertThat(linhas.get(1).notaMaxima()).isEqualByComparingTo("5");
        assertThat(linhas.get(2).avaliacoesNoBimestre()).isEqualTo(1);
        assertThat(linhas.get(2).lancadasNoBimestre()).isZero();

        BoletimDetalhadoResponse resposta = service.gerar(fixture.joao.getId(), 2026);
        assertThat(resposta.disciplinas()).hasSize(1);
        List<Bimestre> bimestres = resposta.disciplinas().getFirst().bimestres();
        assertThat(bimestres).extracting(b -> b.bimestre() + ": " + b.lancadas() + "/" + b.totalAvaliacoes() + " pendentes " + b.pendentes())
                .containsExactly("1: 2/2 pendentes 0", "2: 0/1 pendentes 1", "3: 0/1 pendentes 1");
        assertThat(bimestres.get(1).avaliacoes().getFirst().situacao()).isEqualTo(SituacaoNota.PENDENTE);
        assertThat(bimestres.getFirst().avaliacoes().getFirst().notaId()).isNotNull();
    }

    /** Mesma regra do boletim: o período de cada matrícula decide as pendências. */
    @Test
    void transferidoNaoFicaComPendenciasForaDoPeriodoDeCadaTurma() {
        jdbc.update("INSERT INTO aluno (matricula, nome, data_nascimento) VALUES ('2026000020', 'Bia', '2012-01-01')");
        long bia = jdbc.queryForObject("SELECT id FROM aluno WHERE matricula = '2026000020'", Long.class);
        // Na 1EM (História) de 01/02 a 01/04, transferida para a 9A (Matemática) em 02/04
        jdbc.update("INSERT INTO matricula (aluno_id, turma_id, ano_letivo, status, data_matricula, data_encerramento, motivo) "
                + "VALUES (?, 2, 2026, 'TRANSFERIDA', '2026-02-01', '2026-04-01', 'mudança')", bia);
        jdbc.update("INSERT INTO matricula (aluno_id, turma_id, ano_letivo, status, data_matricula) VALUES (?, 1, 2026, 'ATIVA', '2026-04-02')", bia);
        long origem = jdbc.queryForObject("SELECT id FROM matricula WHERE aluno_id = ? AND turma_id = 2", Long.class, bia);
        // História: o trabalho da fixture (02/03) teve nota; uma prova depois da saída não entra
        nota(avaliacaoDaFixture("Trabalho de pesquisa"), origem, "7");
        avaliacao(2, 4, 3, "PROVA", "Prova de História depois da saída", "2026-06-01", "1", "10");
        // Matemática: a avaliação da fixture (01/03) é anterior à chegada e não entra; a de maio entra pendente
        avaliacao(1, 3, 2, "PROVA", "Prova de maio", "2026-05-10", "1", "10");

        List<LinhaAvaliacao> linhas = repository.avaliacoesDoAluno(bia, 2026);

        assertThat(linhas).extracting(l -> l.disciplinaCodigo() + " " + l.turmaCodigo() + " " + l.descricao() + " " + (l.valor() == null ? "pendente" : l.valor().toPlainString()))
                .containsExactly("HIS 1EM-2026 Trabalho de pesquisa 7.00", "MAT 9A-2026 Prova de maio pendente");
    }

    @Test
    void duasMatriculasNaMesmaTurmaValeANotaDaMaisRecente() {
        long joao = matriculaDoJoao();
        jdbc.update("UPDATE matricula SET status = 'CANCELADA', data_encerramento = '2026-03-05', motivo = 'x' WHERE id = ?", joao);
        jdbc.update("INSERT INTO matricula (aluno_id, turma_id, ano_letivo, status, data_matricula) VALUES (?, 1, 2026, 'ATIVA', '2026-02-01')",
                fixture.joao.getId());
        long nova = jdbc.queryForObject("SELECT max(id) FROM matricula WHERE aluno_id = ?", Long.class, fixture.joao.getId());
        long prova = avaliacaoDaFixture("Avaliação Teste");
        nota(prova, joao, "3");
        nota(prova, nova, "9");

        List<LinhaAvaliacao> linhas = repository.avaliacoesDoAluno(fixture.joao.getId(), 2026);

        assertThat(linhas).hasSize(1);
        assertThat(linhas.getFirst().valor()).isEqualByComparingTo("9");
        assertThat(linhas.getFirst().lancadasNoBimestre()).isEqualTo(1);
    }

    @Test
    void anoSemMatriculaE404ComoNoBoletim() {
        assertThatThrownBy(() -> service.gerar(fixture.joao.getId(), 2024)).isInstanceOf(RecursoNaoEncontradoException.class);
        // Matrícula concluída de 2025, sem nota e com a prova dentro do período: pendente
        jdbc.update("UPDATE avaliacao SET data = '2025-10-10' WHERE descricao = 'Prova final'");
        assertThat(service.gerar(fixture.pedro.getId(), 2025).disciplinas().getFirst().bimestres().getFirst().pendentes()).isEqualTo(1);
    }
}
