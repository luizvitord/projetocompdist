package com.distrischool.gestao_administrativa.horario;

import com.distrischool.gestao_administrativa.relatorio.ArquivoRelatorio;
import com.distrischool.gestao_administrativa.relatorio.FormatoRelatorio;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * Grade de horários da turma ({@code /api/turmas/{id}/horarios}), agenda e relatório de carga
 * horária do professor ({@code /api/professores/{id}/horarios} e {@code .../relatorio}).
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class HorarioController {

    private final HorarioService horarioService;
    private final RelatorioProfessorService relatorioService;
    private final Clock clock;

    @GetMapping("/api/turmas/{turmaId}/horarios")
    public List<HorarioResponse> daTurma(@PathVariable Long turmaId) {
        return horarioService.daTurma(turmaId);
    }

    @PostMapping("/api/turmas/{turmaId}/horarios")
    public ResponseEntity<HorarioResponse> criar(@PathVariable Long turmaId, @Valid @RequestBody HorarioRequest request) {
        HorarioResponse criado = horarioService.criar(turmaId, request);
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(criado.id()).toUri()).body(criado);
    }

    @PutMapping("/api/turmas/{turmaId}/horarios/{horarioId}")
    public HorarioResponse atualizar(@PathVariable Long turmaId, @PathVariable Long horarioId,
                                     @Valid @RequestBody HorarioRequest request) {
        return horarioService.atualizar(turmaId, horarioId, request);
    }

    @DeleteMapping("/api/turmas/{turmaId}/horarios/{horarioId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void excluir(@PathVariable Long turmaId, @PathVariable Long horarioId) {
        horarioService.excluir(turmaId, horarioId);
    }

    /** Agenda semanal do professor; {@code anoLetivo} padrão: o ano corrente. */
    @GetMapping("/api/professores/{professorId}/horarios")
    public List<HorarioResponse> doProfessor(@PathVariable Long professorId,
                                             @RequestParam(required = false) Integer anoLetivo) {
        return horarioService.doProfessor(professorId, anoLetivo);
    }

    /** Turmas, disciplinas, aulas por semana e carga horária semanal; {@code formato=json|csv|pdf}. */
    @GetMapping("/api/professores/{professorId}/relatorio")
    public ResponseEntity<?> relatorio(@PathVariable Long professorId,
                                       @RequestParam(required = false) Integer anoLetivo,
                                       @RequestParam(required = false) String formato) {
        FormatoRelatorio tipo = FormatoRelatorio.de(formato);
        RelatorioProfessorResponse relatorio = relatorioService.gerar(professorId, anoLetivo);
        if (tipo == FormatoRelatorio.JSON) {
            return ResponseEntity.ok(relatorio);
        }
        byte[] arquivo = tipo == FormatoRelatorio.CSV ? relatorioService.csv(relatorio) : relatorioService.pdf(relatorio);
        log.info("Relatório de carga horária exportado: professor {}, ano {}, formato {}, {} ofertas",
                professorId, relatorio.anoLetivo(), tipo, relatorio.ofertas().size());
        String nome = ArquivoRelatorio.nome("carga-horaria-professor-" + professorId, LocalDate.now(clock), tipo);
        return ArquivoRelatorio.download(nome, tipo, arquivo);
    }
}
