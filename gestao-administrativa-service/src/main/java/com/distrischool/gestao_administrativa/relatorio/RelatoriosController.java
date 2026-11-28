package com.distrischool.gestao_administrativa.relatorio;

import com.distrischool.gestao_administrativa.disciplina.DisciplinaRepository;
import com.distrischool.gestao_administrativa.horario.CargaHorariaRepository;
import com.distrischool.gestao_administrativa.horario.CargaHorariaRepository.CargaProfessor;
import com.distrischool.gestao_administrativa.professor.ProfessorRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Relatórios com os dados deste serviço ({@code /api/relatorios/**}, só ADMIN no gateway): carga
 * horária de todos os professores e os totais de cadastro usados na visão geral da escola (que o
 * gestao-escolar-service monta).
 */
@Slf4j
@RestController
@RequestMapping("/api/relatorios")
@RequiredArgsConstructor
public class RelatoriosController {

    private static final DateTimeFormatter GERADO_EM = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    static final List<String> COLUNAS_CARGA = List.of("Professor", "Turmas", "Disciplinas", "Aulas por semana",
            "Carga horária semanal (h)");

    private final CargaHorariaRepository cargaHorariaRepository;
    private final ProfessorRepository professorRepository;
    private final DisciplinaRepository disciplinaRepository;
    private final Clock clock;

    public record CargaHorariaProfessor(Long professorId, String professorNome, long turmas, long disciplinas,
                                        long aulasPorSemana, long minutosPorSemana, BigDecimal horasPorSemana,
                                        String cargaHorariaSemanal) {

        static CargaHorariaProfessor de(CargaProfessor carga) {
            long minutos = carga.minutosPorSemana();
            return new CargaHorariaProfessor(carga.professorId(), carga.professorNome(), carga.turmas(), carga.disciplinas(),
                    carga.aulasPorSemana(), minutos,
                    BigDecimal.valueOf(minutos).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP),
                    (minutos / 60) + "h" + String.format("%02d", minutos % 60));
        }
    }

    public record CargaHorariaResponse(Integer anoLetivo, long totalAulasPorSemana, List<CargaHorariaProfessor> professores) {
    }

    /** Totais de cadastro: professores e disciplinas ativas. */
    public record TotaisResponse(long professores, long disciplinas) {
    }

    @GetMapping("/carga-horaria")
    @Transactional(readOnly = true)
    public ResponseEntity<?> cargaHoraria(@RequestParam(required = false) Integer anoLetivo,
                                          @RequestParam(required = false) String formato) {
        FormatoRelatorio tipo = FormatoRelatorio.de(formato);
        Integer ano = anoLetivo != null ? anoLetivo : Year.now(clock).getValue();
        List<CargaHorariaProfessor> professores = cargaHorariaRepository.porProfessor(ano).stream()
                .map(CargaHorariaProfessor::de).toList();
        CargaHorariaResponse relatorio = new CargaHorariaResponse(ano,
                professores.stream().mapToLong(CargaHorariaProfessor::aulasPorSemana).sum(), professores);
        if (tipo == FormatoRelatorio.JSON) {
            return ResponseEntity.ok(relatorio);
        }
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        if (tipo == FormatoRelatorio.CSV) {
            try (CsvWriter csv = new CsvWriter(saida)) {
                csv.linha(COLUNAS_CARGA);
                professores.forEach(p -> csv.linha(p.professorNome(), p.turmas(), p.disciplinas(), p.aulasPorSemana(),
                        p.horasPorSemana()));
            }
        } else {
            try (PdfTabela pdf = new PdfTabela(saida, "DistriSchool – Carga horária dos professores",
                    List.of("Ano letivo: " + ano, "Gerado em " + GERADO_EM.format(LocalDateTime.now(clock))),
                    COLUNAS_CARGA, new float[]{5, 1.5f, 1.8f, 2, 2.2f}, false)) {
                professores.forEach(p -> pdf.linha(p.professorNome(), String.valueOf(p.turmas()), String.valueOf(p.disciplinas()),
                        String.valueOf(p.aulasPorSemana()), p.cargaHorariaSemanal()));
                pdf.rodape(List.of("Professores: " + professores.size() + "   Aulas por semana: " + relatorio.totalAulasPorSemana()));
            }
        }
        log.info("Relatório de carga horária exportado: ano {}, formato {}, {} professores", ano, tipo, professores.size());
        return ArquivoRelatorio.download(ArquivoRelatorio.nome("carga-horaria-" + ano, LocalDate.now(clock), tipo), tipo,
                saida.toByteArray());
    }

    @GetMapping("/totais")
    @Transactional(readOnly = true)
    public TotaisResponse totais() {
        return new TotaisResponse(professorRepository.count(), disciplinaRepository.countByAtivaTrue());
    }
}
