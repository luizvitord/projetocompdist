package com.distrischool.gestao_escolar.avaliacao;

import com.distrischool.gestao_escolar.avaliacao.NotasAvaliacaoService.AlunoNota;
import com.distrischool.gestao_escolar.avaliacao.NotasAvaliacaoService.NotasAvaliacaoResponse;
import com.distrischool.gestao_escolar.avaliacao.NotasAvaliacaoService.SituacaoNota;
import com.distrischool.gestao_escolar.relatorio.Exportador;
import com.distrischool.gestao_escolar.relatorio.FormatoRelatorio;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;

/**
 * Notas de uma avaliação, só leitura, em {@code formato=json|csv|pdf}. No gateway, como as outras
 * consultas, só ADMIN e PROFESSOR. O arquivo traz só o necessário: nome e número de matrícula do
 * aluno, a nota e a situação.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class NotasAvaliacaoController {

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final NotasAvaliacaoService service;
    private final Clock clock;

    @GetMapping("/api/avaliacoes/{id}/notas/relatorio")
    public ResponseEntity<?> relatorio(@PathVariable Long id, @RequestParam(required = false) String formato) {
        FormatoRelatorio tipo = FormatoRelatorio.de(formato);
        NotasAvaliacaoResponse r = service.gerar(id);
        if (tipo != FormatoRelatorio.JSON) {
            log.info("Notas da avaliação {} exportadas: formato {}, {} alunos", id, tipo, r.totalAlunos());
        }
        String maxima = Exportador.decimal(r.notaMaxima());
        return Exportador.responder(tipo, r, "notas-avaliacao-" + id, clock, () -> new Exportador.Tabela(
                "DistriSchool – Notas da avaliação",
                List.of(r.descricao() + " (" + r.tipo() + ") · " + r.bimestre() + "º bimestre · " + DATA.format(r.data())
                                + " · peso " + Exportador.decimal(r.peso()),
                        "Turma " + r.turmaCodigo() + " · " + (r.disciplinaNome() != null ? r.disciplinaNome() : "disciplina #" + r.disciplinaId())
                                + " · nota máxima " + maxima),
                List.of("Aluno", "Matrícula", "Nota", "Nota máxima", "Situação"),
                new float[]{5, 2.2f, 1.4f, 1.6f, 1.6f},
                r.alunos().stream().map(a -> Arrays.<Object>asList(a.alunoNome(), a.matriculaAluno(), a.nota(),
                        r.notaMaxima(), situacao(a))).toList(),
                r.alunos().stream().map(a -> List.of(a.alunoNome(), a.matriculaAluno(),
                        a.nota() != null ? Exportador.decimal(a.nota()) : "—", maxima, situacao(a))).toList(),
                List.of("Lançadas: " + r.lancadas() + " de " + r.totalAlunos() + " · média " + Exportador.decimal(r.media())
                        + " · maior " + Exportador.decimal(r.maiorNota()) + " · menor " + Exportador.decimal(r.menorNota()))));
    }

    private static String situacao(AlunoNota aluno) {
        return aluno.situacao() == SituacaoNota.LANCADA ? "Lançada" : "Pendente";
    }
}
