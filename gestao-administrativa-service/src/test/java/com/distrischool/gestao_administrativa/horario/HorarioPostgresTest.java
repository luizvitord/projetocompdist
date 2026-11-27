package com.distrischool.gestao_administrativa.horario;

import com.distrischool.gestao_administrativa.PostgresJpaTest;
import com.distrischool.gestao_administrativa.calendario.CalendarioService;
import com.distrischool.gestao_administrativa.calendario.EventoCalendarioRequest;
import com.distrischool.gestao_administrativa.calendario.EventoCalendarioResponse;
import com.distrischool.gestao_administrativa.calendario.TipoEventoCalendario;
import com.distrischool.gestao_administrativa.common.RegraNegocioException;
import com.distrischool.gestao_administrativa.common.RelogioConfig;
import com.distrischool.gestao_administrativa.disciplina.Disciplina;
import com.distrischool.gestao_administrativa.disciplina.DisciplinaRepository;
import com.distrischool.gestao_administrativa.disciplina.DisciplinaService;
import com.distrischool.gestao_administrativa.event.ScheduleUpdatedEvent;
import com.distrischool.gestao_administrativa.professor.Professor;
import com.distrischool.gestao_administrativa.professor.ProfessorRepository;
import com.distrischool.gestao_administrativa.professor.ProfessorService;
import com.distrischool.gestao_administrativa.turma.MontadorScheduleUpdated;
import com.distrischool.gestao_administrativa.turma.Turma;
import com.distrischool.gestao_administrativa.turma.TurmaRepository;
import com.distrischool.gestao_administrativa.turma.TurmaService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;

import static com.distrischool.gestao_administrativa.horario.GradeFixture.aula;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Grade, conflitos, carga horária e calendário contra um PostgreSQL 17 real (schema das migrations,
 * validado pelo Hibernate). Cada teste roda numa transação desfeita no fim.
 */
@Import({HorarioService.class, VerificadorConflitos.class, BloqueiosGrade.class, MontadorScheduleUpdated.class,
        CargaHorariaRepository.class, RelatorioProfessorService.class, ProfessorService.class, TurmaService.class,
        DisciplinaService.class, CalendarioService.class, RelogioConfig.class})
class HorarioPostgresTest extends PostgresJpaTest {

    @Autowired
    private HorarioService horarioService;
    @Autowired
    private TurmaService turmaService;
    @Autowired
    private RelatorioProfessorService relatorioService;
    @Autowired
    private CalendarioService calendarioService;
    @Autowired
    private MontadorScheduleUpdated montador;
    @Autowired
    private ProfessorRepository professorRepository;
    @Autowired
    private DisciplinaRepository disciplinaRepository;
    @Autowired
    private TurmaRepository turmaRepository;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private CargaHorariaRepository cargaHorariaRepository;

    private Professor joao;
    private Professor marina;
    private Disciplina matematica;
    private Disciplina fisica;
    private Disciplina historia;
    private Turma turma1A;
    private Turma turma1B;
    private Turma turma1A2025;

    @BeforeEach
    void dados() {
        GradeFixture fixture = new GradeFixture(professorRepository, disciplinaRepository, turmaRepository);
        joao = fixture.professor("João Prado");
        marina = fixture.professor("Marina Reis");
        matematica = fixture.disciplina("MAT", "Matemática");
        fisica = fixture.disciplina("FIS", "Física");
        historia = fixture.disciplina("HIS", "História");
        turma1A = fixture.turma("1A", 2026);
        turma1B = fixture.turma("1B", 2026);
        turma1A2025 = fixture.turma("1A-2025", 2025);
        fixture.ofertar(turma1A, matematica, joao);
        fixture.ofertar(turma1A, historia, null);
        fixture.ofertar(turma1B, fisica, joao);
        fixture.ofertar(turma1A2025, matematica, joao);
    }

    @Test
    void gradeDaTurmaVemNaOrdemDaSemanaComDisciplinaProfessorESala() {
        horarioService.criar(turma1A.getId(), aula(matematica, DiaSemana.TERCA, "07:00", "08:00", null));
        horarioService.criar(turma1A.getId(), aula(matematica, DiaSemana.SEGUNDA, "09:00", "10:00", "Sala 3"));
        horarioService.criar(turma1A.getId(), aula(historia, DiaSemana.SEGUNDA, "07:00", "08:00", null));

        List<HorarioResponse> grade = horarioService.daTurma(turma1A.getId());

        assertThat(grade).extracting(h -> h.diaSemana() + " " + h.horaInicio() + " " + h.disciplinaCodigo())
                .containsExactly("SEGUNDA 07:00 HIS", "SEGUNDA 09:00 MAT", "TERCA 07:00 MAT");
        assertThat(grade.get(1).professorNome()).isEqualTo("João Prado");
        assertThat(grade.get(1).sala()).isEqualTo("Sala 3");
        assertThat(grade.get(0).professorId()).isNull();
    }

    @Test
    void mesmaTurmaNoMesmoHorarioE409() {
        horarioService.criar(turma1A.getId(), aula(matematica, DiaSemana.SEGUNDA, "07:00", "08:00", null));

        assertThatThrownBy(() -> horarioService.criar(turma1A.getId(), aula(historia, DiaSemana.SEGUNDA, "07:30", "08:30", null)))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessage("A turma 1A já tem aula de Matemática na segunda, 07:00–08:00");
    }

    @Test
    void professorNaoTemDuasAulasAoMesmoTempoEmTurmasDiferentes() {
        horarioService.criar(turma1A.getId(), aula(matematica, DiaSemana.SEGUNDA, "07:00", "08:00", null));

        assertThatThrownBy(() -> horarioService.criar(turma1B.getId(), aula(fisica, DiaSemana.SEGUNDA, "07:50", "08:40", null)))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessage("O professor João Prado já tem aula de Matemática na turma 1A na segunda, 07:00–08:00");
    }

    @Test
    void aulaEncostadaOutroDiaEOutroAnoLetivoNaoConflitam() {
        horarioService.criar(turma1A.getId(), aula(matematica, DiaSemana.SEGUNDA, "07:00", "08:00", "Lab"));

        horarioService.criar(turma1B.getId(), aula(fisica, DiaSemana.SEGUNDA, "08:00", "09:00", "Lab"));
        horarioService.criar(turma1B.getId(), aula(fisica, DiaSemana.TERCA, "07:00", "08:00", "Lab"));
        // Mesma hora, mesmo professor e mesma sala, mas a turma é de 2025
        horarioService.criar(turma1A2025.getId(), aula(matematica, DiaSemana.SEGUNDA, "07:00", "08:00", "Lab"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM horario_aula", Integer.class)).isEqualTo(4);
    }

    @Test
    void salaOcupadaE409SemDiferenciarMaiusculas() {
        horarioService.criar(turma1A.getId(), aula(historia, DiaSemana.QUARTA, "10:00", "11:00", "Laboratório 1"));

        assertThatThrownBy(() -> horarioService.criar(turma1B.getId(),
                aula(fisica, DiaSemana.QUARTA, "10:30", "11:30", " laboratório 1 ")))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessage("A sala Laboratório 1 já está ocupada por História na turma 1A na quarta, 10:00–11:00");
    }

    @Test
    void editarUmHorarioNaoConflitaConsigoMasConfereOsOutros() {
        HorarioResponse aula = horarioService.criar(turma1A.getId(), aula(matematica, DiaSemana.SEGUNDA, "07:00", "08:00", null));
        horarioService.criar(turma1A.getId(), aula(historia, DiaSemana.SEGUNDA, "09:00", "10:00", null));

        HorarioResponse editada = horarioService.atualizar(turma1A.getId(), aula.id(),
                aula(matematica, DiaSemana.SEGUNDA, "07:30", "08:30", "Sala 2"));
        assertThat(editada.horaInicio().toString()).isEqualTo("07:30");

        assertThatThrownBy(() -> horarioService.atualizar(turma1A.getId(), aula.id(),
                aula(matematica, DiaSemana.SEGUNDA, "08:30", "09:30", null)))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessageContaining("História");
    }

    @Test
    void trocaDeProfessorDeOfertaComHorariosConfereAGradeDoNovoProfessor() {
        // Marina dá Física na 1B às segundas 07:00-08:00; a Matemática da 1A (João) é no mesmo horário
        turmaService.ofertarDisciplina(turma1B.getId(), fisica.getId(), marina.getId());
        horarioService.criar(turma1B.getId(), aula(fisica, DiaSemana.SEGUNDA, "07:00", "08:00", null));
        horarioService.criar(turma1A.getId(), aula(matematica, DiaSemana.SEGUNDA, "07:00", "08:00", null));

        assertThatThrownBy(() -> turmaService.ofertarDisciplina(turma1A.getId(), matematica.getId(), marina.getId()))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessage("O professor Marina Reis já tem aula de Física na turma 1B na segunda, 07:00–08:00");

        // Sem conflito, a troca é aceita
        turmaService.ofertarDisciplina(turma1A.getId(), historia.getId(), marina.getId());
        assertThat(horarioService.doProfessor(marina.getId(), 2026)).extracting(HorarioResponse::turmaCodigo)
                .containsExactly("1B");
    }

    @Test
    void retirarAOfertaRemoveOsHorariosDelaEOEventoTrazAGradeAtual() {
        horarioService.criar(turma1A.getId(), aula(matematica, DiaSemana.SEGUNDA, "07:00", "08:00", null));
        horarioService.criar(turma1A.getId(), aula(historia, DiaSemana.TERCA, "07:00", "08:00", "Sala 1"));

        ScheduleUpdatedEvent evento = montador.montar(turmaRepository.findById(turma1A.getId()).orElseThrow(),
                ScheduleUpdatedEvent.Acao.ATUALIZADA);
        assertThat(evento.horarios()).extracting(h -> h.diaSemana() + " " + h.horaInicio() + " " + h.sala())
                .containsExactly("SEGUNDA 07:00 null", "TERCA 07:00 Sala 1");

        turmaService.retirarDisciplina(turma1A.getId(), historia.getId());
        entityManager.flush();
        entityManager.clear();

        assertThat(horarioService.daTurma(turma1A.getId())).extracting(HorarioResponse::disciplinaCodigo)
                .containsExactly("MAT");
    }

    @Test
    void agendaDoProfessorSoDoAnoLetivoPedido() {
        horarioService.criar(turma1A.getId(), aula(matematica, DiaSemana.SEGUNDA, "07:00", "08:00", null));
        horarioService.criar(turma1A2025.getId(), aula(matematica, DiaSemana.SEGUNDA, "07:00", "08:00", null));

        assertThat(horarioService.doProfessor(joao.getId(), 2026)).extracting(HorarioResponse::turmaCodigo)
                .containsExactly("1A");
        assertThat(horarioService.doProfessor(joao.getId(), 2025)).extracting(HorarioResponse::turmaCodigo)
                .containsExactly("1A-2025");
    }

    @Test
    void cargaHorariaSomaAsDuracoesNoBancoEIncluiOfertasSemHorario() {
        horarioService.criar(turma1A.getId(), aula(matematica, DiaSemana.SEGUNDA, "07:00", "07:50", null));
        horarioService.criar(turma1A.getId(), aula(matematica, DiaSemana.QUARTA, "07:00", "07:50", null));
        horarioService.criar(turma1A.getId(), aula(matematica, DiaSemana.SEXTA, "10:00", "11:40", null));

        RelatorioProfessorResponse relatorio = relatorioService.gerar(joao.getId(), 2026);

        assertThat(relatorio.professorNome()).isEqualTo("João Prado");
        assertThat(relatorio.totalTurmas()).isEqualTo(2);
        assertThat(relatorio.aulasPorSemana()).isEqualTo(3);
        assertThat(relatorio.minutosPorSemana()).isEqualTo(200);
        assertThat(relatorio.cargaHorariaSemanal()).isEqualTo("3h20");
        assertThat(relatorio.horasPorSemana()).isEqualByComparingTo("3.33");
        assertThat(relatorio.ofertas()).extracting(o -> o.turmaCodigo() + " " + o.disciplinaCodigo() + " "
                        + o.aulasPorSemana() + " " + o.minutosPorSemana())
                .containsExactly("1A MAT 3 200", "1B FIS 0 0");
    }

    @Test
    void cargaHorariaDeTodosOsProfessoresAgregadaNoBancoIncluiQuemNaoTemAula() {
        horarioService.criar(turma1A.getId(), aula(matematica, DiaSemana.SEGUNDA, "07:00", "07:50", null));
        horarioService.criar(turma1B.getId(), aula(fisica, DiaSemana.TERCA, "07:00", "08:40", null));
        // Aula de 2025 não entra no relatório de 2026
        horarioService.criar(turma1A2025.getId(), aula(matematica, DiaSemana.SEGUNDA, "07:00", "07:50", null));

        List<CargaHorariaRepository.CargaProfessor> cargas = cargaHorariaRepository.porProfessor(2026);

        assertThat(cargas).extracting(c -> c.professorNome() + " " + c.turmas() + " " + c.disciplinas() + " "
                        + c.aulasPorSemana() + " " + c.minutosPorSemana())
                .containsExactly("João Prado 2 2 2 150", "Marina Reis 0 0 0 0");
    }

    @Test
    void calendarioTrazEventosQueCruzamOPeriodoEOsDaEscolaJuntoComOsDaTurma() {
        calendarioService.criar(evento("Proclamação da República", TipoEventoCalendario.FERIADO, "2026-11-15", "2026-11-15", null));
        calendarioService.criar(evento("Semana de provas 1A", TipoEventoCalendario.EVENTO, "2026-11-10", "2026-11-14", turma1A.getId()));
        calendarioService.criar(evento("Reunião 1B", TipoEventoCalendario.REUNIAO, "2026-11-20", "2026-11-20", turma1B.getId()));

        assertThat(titulos(calendarioService.buscar(LocalDate.parse("2026-11-14"), LocalDate.parse("2026-11-30"), null)))
                .containsExactly("Semana de provas 1A", "Proclamação da República", "Reunião 1B");
        assertThat(titulos(calendarioService.buscar(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), turma1A.getId())))
                .containsExactly("Semana de provas 1A", "Proclamação da República");
        assertThat(titulos(calendarioService.buscar(LocalDate.parse("2026-11-16"), LocalDate.parse("2026-11-19"), null)))
                .isEmpty();
    }

    @Test
    void excluirATurmaRemoveAGradeEOsEventosDela() {
        horarioService.criar(turma1B.getId(), aula(fisica, DiaSemana.SEGUNDA, "07:00", "08:00", null));
        calendarioService.criar(evento("Reunião 1B", TipoEventoCalendario.REUNIAO, "2026-11-20", "2026-11-20", turma1B.getId()));

        // O evento do calendário carregado nesta transação ficaria na sessão apontando para a turma
        // removida; numa requisição real a exclusão roda numa transação nova
        entityManager.flush();
        entityManager.clear();
        turmaService.excluir(turma1B.getId());
        entityManager.flush();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM horario_aula", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evento_calendario", Integer.class)).isZero();
    }

    private static EventoCalendarioRequest evento(String titulo, TipoEventoCalendario tipo, String inicio, String fim, Long turmaId) {
        return new EventoCalendarioRequest(titulo, null, tipo, LocalDate.parse(inicio), LocalDate.parse(fim), turmaId);
    }

    private static List<String> titulos(List<EventoCalendarioResponse> eventos) {
        return eventos.stream().map(EventoCalendarioResponse::titulo).toList();
    }
}
