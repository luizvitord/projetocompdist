package com.distrischool.gestao_escolar.frequencia;

import com.distrischool.gestao_escolar.relatorio.Exportador;
import com.distrischool.gestao_escolar.relatorio.FormatoRelatorio;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/frequencias")
@RequiredArgsConstructor
public class FrequenciaController {

    private final ChamadaService chamadaService;
    private final RelatorioFrequenciaService relatorioService;
    private final Clock clock;

    @PostMapping("/chamadas")
    public ResponseEntity<ChamadaResponse> registrar(@Valid @RequestBody ChamadaRequest request) {
        ChamadaResponse criada = chamadaService.registrar(request);
        var location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(criada.id()).toUri();
        return ResponseEntity.created(location).body(criada);
    }

    @GetMapping("/chamadas")
    public PagedModel<ChamadaResponse> buscar(
            @RequestParam(required = false) Long turmaId,
            @RequestParam(required = false) Long disciplinaId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataFim,
            @PageableDefault(size = 20, sort = "data", direction = Sort.Direction.DESC) Pageable pageable) {
        return new PagedModel<>(chamadaService.buscar(turmaId, disciplinaId, dataInicio, dataFim, pageable));
    }

    @GetMapping("/chamadas/{id}")
    public ChamadaResponse buscarPorId(@PathVariable Long id) {
        return chamadaService.buscarPorId(id);
    }

    @PutMapping("/chamadas/{id}")
    public ChamadaResponse atualizar(@PathVariable Long id, @Valid @RequestBody ChamadaRequest request) {
        return chamadaService.atualizar(id, request);
    }

    /** Por aluno: aulas, presenças, faltas, atrasos e percentual; {@code formato=json|csv|pdf} (padrão json). */
    @GetMapping("/relatorio")
    public ResponseEntity<?> relatorio(
            @RequestParam Long turmaId,
            @RequestParam(required = false) Long disciplinaId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataInicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dataFim,
            @RequestParam(required = false) String formato) {
        FormatoRelatorio tipo = FormatoRelatorio.de(formato);
        RelatorioFrequenciaResponse relatorio = relatorioService.relatorio(turmaId, disciplinaId, dataInicio, dataFim);
        if (tipo != FormatoRelatorio.JSON) {
            log.info("Relatório de frequência exportado: turma {}, disciplina {}, formato {}, {} alunos",
                    turmaId, disciplinaId, tipo, relatorio.alunos().size());
        }
        return Exportador.responder(tipo, relatorio, "frequencia-turma-" + turmaId, clock, () -> new Exportador.Tabela(
                "DistriSchool – Frequência da turma",
                List.of("Turma #" + turmaId + (disciplinaId != null ? " · disciplina #" + disciplinaId : " · todas as disciplinas"),
                        "Período: " + (dataInicio != null ? dataInicio : "início") + " a " + (dataFim != null ? dataFim : "hoje")
                                + " · mínimo de " + Exportador.decimal(relatorio.minimoPercentual()) + "%"),
                List.of("Matrícula", "Nome", "Aulas", "Presenças", "Faltas", "Atrasos", "Frequência (%)", "Abaixo do mínimo"),
                new float[]{2.2f, 5, 1.2f, 1.6f, 1.2f, 1.4f, 2, 2},
                relatorio.alunos().stream().map(a -> java.util.Arrays.<Object>asList(a.numeroMatricula(), a.nome(), a.totalAulas(),
                        a.presencas(), a.faltas(), a.atrasos(), a.percentual(), a.abaixoDoMinimo() ? "Sim" : "Não")).toList(),
                relatorio.alunos().stream().map(a -> List.of(a.numeroMatricula(), a.nome(), String.valueOf(a.totalAulas()),
                        String.valueOf(a.presencas()), String.valueOf(a.faltas()), String.valueOf(a.atrasos()),
                        Exportador.decimal(a.percentual()), a.abaixoDoMinimo() ? "Sim" : "Não")).toList(),
                List.of()));
    }

    @GetMapping("/alunos/{alunoId}")
    public FrequenciaAlunoResponse porAluno(@PathVariable Long alunoId, @RequestParam Integer anoLetivo) {
        return relatorioService.porAluno(alunoId, anoLetivo);
    }
}
