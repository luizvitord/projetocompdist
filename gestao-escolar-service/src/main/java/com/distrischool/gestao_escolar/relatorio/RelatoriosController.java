package com.distrischool.gestao_escolar.relatorio;

import com.distrischool.gestao_escolar.avaliacao.RelatorioDesempenhoService;
import com.distrischool.gestao_escolar.avaliacao.RelatorioDesempenhoService.DesempenhoDisciplina;
import com.distrischool.gestao_escolar.avaliacao.RelatorioDesempenhoService.DesempenhoResponse;
import com.distrischool.gestao_escolar.relatorio.RelatoriosRepository.OcupacaoTurma;
import com.distrischool.gestao_escolar.turma.AdministrativaClient;
import com.distrischool.gestao_escolar.turma.AdministrativaClient.TotaisAdministrativos;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Relatórios gerais com os dados deste serviço ({@code /api/relatorios/**}, só ADMIN no gateway), em
 * {@code formato=json|csv|pdf}: desempenho da turma por disciplina, ocupação das turmas e visão geral
 * da escola. Os totais de professores e disciplinas da visão geral vêm do gestao-administrativa-service
 * pelo {@link AdministrativaClient} (nunca pelo banco dele); fora do ar, saem vazios.
 */
@Slf4j
@RestController
@RequestMapping("/api/relatorios")
@RequiredArgsConstructor
public class RelatoriosController {

    private final RelatorioDesempenhoService desempenhoService;
    private final RelatoriosRepository repository;
    private final AdministrativaClient administrativaClient;
    private final Clock clock;

    @GetMapping("/desempenho")
    public ResponseEntity<?> desempenho(@RequestParam Long turmaId, @RequestParam(required = false) Long disciplinaId,
                                        @RequestParam(required = false) String formato) {
        FormatoRelatorio tipo = FormatoRelatorio.de(formato);
        DesempenhoResponse relatorio = desempenhoService.gerar(turmaId, disciplinaId);
        registrar("desempenho", tipo, relatorio.disciplinas().size());
        return Exportador.responder(tipo, relatorio, "desempenho-" + relatorio.turmaCodigo(), clock, () -> {
            List<List<Object>> csv = new ArrayList<>();
            List<List<String>> pdf = new ArrayList<>();
            for (DesempenhoDisciplina d : relatorio.disciplinas()) {
                csv.add(java.util.Arrays.asList(d.nome(), d.alunos(), d.mediaTurma(), d.maiorMedia(), d.menorMedia(),
                        d.aprovados(), d.emRecuperacao(), d.reprovados(), d.semNotas()));
                pdf.add(List.of(d.nome(), String.valueOf(d.alunos()), Exportador.decimal(d.mediaTurma()),
                        Exportador.decimal(d.maiorMedia()), Exportador.decimal(d.menorMedia()), String.valueOf(d.aprovados()),
                        String.valueOf(d.emRecuperacao()), String.valueOf(d.reprovados()), String.valueOf(d.semNotas())));
            }
            return new Exportador.Tabela("DistriSchool – Desempenho da turma " + relatorio.turmaCodigo(),
                    List.of("Turma: " + relatorio.turmaCodigo() + " · " + relatorio.turmaNome() + " (" + relatorio.anoLetivo() + ")",
                            "Média para aprovação: " + Exportador.decimal(relatorio.mediaAprovacao())
                                    + ". Em curso, a situação é parcial (abaixo da média = em recuperação)."),
                    List.of("Disciplina", "Alunos", "Média da turma", "Maior média", "Menor média", "Aprovados",
                            "Em recuperação", "Reprovados", "Sem notas"),
                    new float[]{4, 1.3f, 1.6f, 1.6f, 1.6f, 1.6f, 1.8f, 1.6f, 1.4f}, csv, pdf, List.of());
        });
    }

    public record OcupacaoLinha(Long turmaId, String codigo, String nome, String turno, Integer capacidade,
                                long matriculados, Long vagas, BigDecimal percentualOcupacao) {
    }

    public record OcupacaoResponse(Integer anoLetivo, long capacidadeTotal, long matriculadosTotal, List<OcupacaoLinha> turmas) {
    }

    @GetMapping("/ocupacao")
    @Transactional(readOnly = true)
    public ResponseEntity<?> ocupacao(@RequestParam(required = false) Integer anoLetivo,
                                      @RequestParam(required = false) String formato) {
        FormatoRelatorio tipo = FormatoRelatorio.de(formato);
        Integer ano = anoOuCorrente(anoLetivo);
        List<OcupacaoLinha> turmas = repository.ocupacao(ano).stream().map(RelatoriosController::linha).toList();
        OcupacaoResponse relatorio = new OcupacaoResponse(ano,
                turmas.stream().filter(t -> t.capacidade() != null).mapToLong(OcupacaoLinha::capacidade).sum(),
                turmas.stream().mapToLong(OcupacaoLinha::matriculados).sum(), turmas);
        registrar("ocupacao", tipo, turmas.size());
        return Exportador.responder(tipo, relatorio, "ocupacao-turmas-" + ano, clock, () -> new Exportador.Tabela(
                "DistriSchool – Ocupação das turmas", List.of("Ano letivo: " + ano),
                List.of("Turma", "Nome", "Turno", "Capacidade", "Matriculados", "Vagas", "Ocupação (%)"),
                new float[]{2, 4, 1.6f, 1.6f, 1.8f, 1.4f, 1.8f},
                turmas.stream().map(t -> java.util.Arrays.<Object>asList(t.codigo(), t.nome(), t.turno(), t.capacidade(),
                        t.matriculados(), t.vagas(), t.percentualOcupacao())).toList(),
                turmas.stream().map(t -> List.of(t.codigo(), t.nome(), t.turno(), t.capacidade() == null ? "sem limite" : String.valueOf(t.capacidade()),
                        String.valueOf(t.matriculados()), t.vagas() == null ? "—" : String.valueOf(t.vagas()),
                        Exportador.decimal(t.percentualOcupacao()))).toList(),
                List.of("Matriculados: " + relatorio.matriculadosTotal() + " de " + relatorio.capacidadeTotal()
                        + " vagas (turmas com capacidade definida)")));
    }

    private static OcupacaoLinha linha(OcupacaoTurma t) {
        Long vagas = t.capacidade() == null ? null : Math.max(0L, t.capacidade() - t.matriculados());
        BigDecimal percentual = t.capacidade() == null || t.capacidade() == 0 ? null
                : BigDecimal.valueOf(t.matriculados() * 100L).divide(BigDecimal.valueOf(t.capacidade()), 1, RoundingMode.HALF_UP);
        return new OcupacaoLinha(t.turmaId(), t.codigo(), t.nome(), t.turno(), t.capacidade(), t.matriculados(), vagas, percentual);
    }

    /** {@code professores} e {@code disciplinas} vêm nulos se o gestao-administrativa-service não responder. */
    public record VisaoGeralResponse(Integer anoLetivo, long alunos, long turmas, Long professores, Long disciplinas,
                                     long matriculasAtivas, BigDecimal frequenciaMedia, BigDecimal mediaGeral,
                                     boolean dadosAdministrativosDisponiveis) {
    }

    @GetMapping("/visao-geral")
    @Transactional(readOnly = true)
    public ResponseEntity<?> visaoGeral(@RequestParam(required = false) Integer anoLetivo,
                                        @RequestParam(required = false) String formato) {
        FormatoRelatorio tipo = FormatoRelatorio.de(formato);
        Integer ano = anoOuCorrente(anoLetivo);
        RelatoriosRepository.Totais totais = repository.totais(ano);
        Optional<TotaisAdministrativos> administrativos = administrativaClient.buscarTotais();
        VisaoGeralResponse relatorio = new VisaoGeralResponse(ano, totais.alunos(), totais.turmas(),
                administrativos.map(TotaisAdministrativos::professores).orElse(null),
                administrativos.map(TotaisAdministrativos::disciplinas).orElse(null),
                totais.matriculasAtivas(), totais.frequenciaMedia(), totais.mediaGeral(), administrativos.isPresent());
        registrar("visao-geral", tipo, 1);
        List<List<Object>> csv = List.of(
                java.util.Arrays.asList("Alunos cadastrados", relatorio.alunos()),
                java.util.Arrays.asList("Turmas no ano", relatorio.turmas()),
                java.util.Arrays.asList("Professores", relatorio.professores()),
                java.util.Arrays.asList("Disciplinas ativas", relatorio.disciplinas()),
                java.util.Arrays.asList("Matrículas ativas", relatorio.matriculasAtivas()),
                java.util.Arrays.asList("Frequência média (%)", relatorio.frequenciaMedia()),
                java.util.Arrays.asList("Média geral (0 a 10)", relatorio.mediaGeral()));
        return Exportador.responder(tipo, relatorio, "visao-geral-" + ano, clock, () -> new Exportador.Tabela(
                "DistriSchool – Visão geral da escola", List.of("Ano letivo: " + ano),
                List.of("Indicador", "Valor"), new float[]{4, 2}, csv,
                csv.stream().map(l -> List.of(String.valueOf(l.get(0)), l.get(1) == null ? "indisponível"
                        : l.get(1) instanceof BigDecimal d ? Exportador.decimal(d) : String.valueOf(l.get(1)))).toList(),
                relatorio.dadosAdministrativosDisponiveis() ? List.of()
                        : List.of("Professores e disciplinas indisponíveis: o gestao-administrativa-service não respondeu.")));
    }

    private Integer anoOuCorrente(Integer anoLetivo) {
        return anoLetivo != null ? anoLetivo : Year.now(clock).getValue();
    }

    private static void registrar(String relatorio, FormatoRelatorio tipo, int linhas) {
        if (tipo != FormatoRelatorio.JSON) {
            log.info("Relatório {} exportado: formato {}, {} linhas", relatorio, tipo, linhas);
        }
    }
}
