package com.distrischool.gestao_administrativa.horario;

import com.distrischool.gestao_administrativa.PostgresJpaTest;
import com.distrischool.gestao_administrativa.common.RegraNegocioException;
import com.distrischool.gestao_administrativa.common.RelogioConfig;
import com.distrischool.gestao_administrativa.disciplina.Disciplina;
import com.distrischool.gestao_administrativa.disciplina.DisciplinaRepository;
import com.distrischool.gestao_administrativa.professor.Professor;
import com.distrischool.gestao_administrativa.professor.ProfessorRepository;
import com.distrischool.gestao_administrativa.professor.ProfessorService;
import com.distrischool.gestao_administrativa.turma.MontadorScheduleUpdated;
import com.distrischool.gestao_administrativa.turma.Turma;
import com.distrischool.gestao_administrativa.turma.TurmaRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.distrischool.gestao_administrativa.horario.GradeFixture.aula;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Dois cadastros simultâneos que conflitam: o segundo espera o bloqueio do primeiro e, depois do
 * commit dele, encontra o conflito (409). Sem os bloqueios, os dois passariam pela verificação e
 * gravariam horários sobrepostos.
 * <p>
 * Determinístico: o primeiro cadastro roda numa transação que só termina quando o teste manda, e o
 * teste confere que o segundo fica esperando enquanto isso. Transações reais (sem o rollback
 * automático do {@code @DataJpaTest}); os dados são apagados no fim.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({HorarioService.class, VerificadorConflitos.class, BloqueiosGrade.class, MontadorScheduleUpdated.class,
        ProfessorService.class, RelogioConfig.class})
class HorarioConcorrenciaTest extends PostgresJpaTest {

    @Autowired
    private HorarioService horarioService;
    @Autowired
    private ProfessorRepository professorRepository;
    @Autowired
    private DisciplinaRepository disciplinaRepository;
    @Autowired
    private TurmaRepository turmaRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbc;

    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private TransactionTemplate transacao;

    private Turma turmaA;
    private Turma turmaB;
    private Turma turmaC;
    private Disciplina matematica;
    private Disciplina fisica;
    private Disciplina quimica;

    @BeforeEach
    void dados() {
        transacao = new TransactionTemplate(transactionManager);
        transacao.executeWithoutResult(status -> {
            GradeFixture fixture = new GradeFixture(professorRepository, disciplinaRepository, turmaRepository);
            Professor joao = fixture.professor("João Prado");
            Professor ana = fixture.professor("Ana Lima");
            matematica = fixture.disciplina("MAT", "Matemática");
            fisica = fixture.disciplina("FIS", "Física");
            quimica = fixture.disciplina("QUI", "Química");
            turmaA = fixture.turma("1A", 2026);
            turmaB = fixture.turma("1B", 2026);
            turmaC = fixture.turma("1C", 2026);
            fixture.ofertar(turmaA, matematica, joao);
            fixture.ofertar(turmaB, fisica, joao);
            fixture.ofertar(turmaC, quimica, ana);
        });
    }

    @AfterEach
    void limpar() {
        executor.shutdownNow();
        jdbc.execute("TRUNCATE horario_aula, evento_calendario, turma_disciplina, turma_professor, turma, disciplina, "
                + "professor, outbox_evento RESTART IDENTITY CASCADE");
    }

    @Test
    void segundoCadastroDoMesmoProfessorEsperaOPrimeiroEDepoisRecebe409() throws Exception {
        corrida(() -> horarioService.criar(turmaA.getId(), aula(matematica, DiaSemana.SEGUNDA, "07:00", "08:00", null)),
                () -> horarioService.criar(turmaB.getId(), aula(fisica, DiaSemana.SEGUNDA, "07:30", "08:30", null)),
                "O professor João Prado já tem aula de Matemática na turma 1A na segunda, 07:00–08:00");
    }

    @Test
    void segundoCadastroNaMesmaSalaEsperaOPrimeiroEDepoisRecebe409() throws Exception {
        // Professores e turmas diferentes: só a sala é disputada (advisory lock)
        corrida(() -> horarioService.criar(turmaA.getId(), aula(matematica, DiaSemana.TERCA, "09:00", "10:00", "Lab 2")),
                () -> horarioService.criar(turmaC.getId(), aula(quimica, DiaSemana.TERCA, "09:30", "10:30", "LAB 2")),
                "A sala Lab 2 já está ocupada por Matemática na turma 1A na terça, 09:00–10:00");
    }

    private void corrida(Runnable primeiro, Runnable segundo, String conflitoEsperado) throws Exception {
        CountDownLatch primeiroGravou = new CountDownLatch(1);
        CountDownLatch liberarCommit = new CountDownLatch(1);

        // 1. Grava o primeiro horário e segura a transação aberta (com os bloqueios)
        CompletableFuture<Void> tarefa1 = CompletableFuture.runAsync(() -> transacao.executeWithoutResult(status -> {
            primeiro.run();
            primeiroGravou.countDown();
            aguardar(liberarCommit);
        }), executor);
        assertThat(primeiroGravou.await(10, TimeUnit.SECONDS)).isTrue();

        // 2. O segundo começa e fica bloqueado
        CompletableFuture<Void> tarefa2 = CompletableFuture.runAsync(segundo, executor);
        Thread.sleep(1_000);
        assertThat(tarefa2).as("o segundo cadastro deve esperar o bloqueio do primeiro").isNotDone();

        // 3. Commit do primeiro: o segundo segue, vê o horário gravado e recusa
        liberarCommit.countDown();
        tarefa1.get(10, TimeUnit.SECONDS);
        assertThatThrownBy(() -> tarefa2.get(10, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(RegraNegocioException.class)
                .hasMessage(conflitoEsperado);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM horario_aula", Integer.class)).isEqualTo(1);
    }

    private static void aguardar(CountDownLatch latch) {
        try {
            latch.await(15, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
