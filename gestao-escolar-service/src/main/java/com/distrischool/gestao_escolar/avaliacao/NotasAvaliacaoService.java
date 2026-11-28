package com.distrischool.gestao_escolar.avaliacao;

import com.distrischool.gestao_escolar.avaliacao.NotasAvaliacaoRepository.LinhaNota;
import com.distrischool.gestao_escolar.matricula.StatusMatricula;
import com.distrischool.gestao_escolar.turma.TurmaDisciplinaReplica;
import com.distrischool.gestao_escolar.turma.TurmaReplica;
import com.distrischool.gestao_escolar.turma.TurmaReplicaService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Notas de uma avaliação, só leitura ({@code GET /api/avaliacoes/{id}/notas/relatorio}): cada aluno com a
 * nota ou pendente, e a média, a maior e a menor nota das lançadas.
 */
@Service
@RequiredArgsConstructor
public class NotasAvaliacaoService {

    private final AvaliacaoService avaliacaoService;
    private final TurmaReplicaService turmaReplicaService;
    private final NotasAvaliacaoRepository repository;

    public enum SituacaoNota { LANCADA, PENDENTE }

    public record AlunoNota(Long matriculaId, Long alunoId, String matriculaAluno, String alunoNome,
                            StatusMatricula statusMatricula, Long notaId, BigDecimal nota, SituacaoNota situacao) {
    }

    /** {@code media}, {@code maiorNota} e {@code menorNota} vêm nulos enquanto nenhuma nota foi lançada. */
    public record NotasAvaliacaoResponse(Long avaliacaoId, String descricao, TipoAvaliacao tipo, LocalDate data,
                                         Integer bimestre, BigDecimal peso, BigDecimal notaMaxima, Long turmaId,
                                         String turmaCodigo, String turmaNome, Long disciplinaId, String disciplinaCodigo,
                                         String disciplinaNome, int totalAlunos, int lancadas, int pendentes,
                                         BigDecimal media, BigDecimal maiorNota, BigDecimal menorNota,
                                         List<AlunoNota> alunos) {
    }

    @Transactional(readOnly = true)
    public NotasAvaliacaoResponse gerar(Long avaliacaoId) {
        Avaliacao avaliacao = avaliacaoService.obter(avaliacaoId);
        TurmaReplica turma = turmaReplicaService.obter(avaliacao.getTurmaId());
        TurmaDisciplinaReplica disciplina = turma.disciplina(avaliacao.getDisciplinaId()).orElse(null);

        List<AlunoNota> alunos = repository.notasDaAvaliacao(avaliacaoId, avaliacao.getTurmaId()).stream()
                .map(NotasAvaliacaoService::alunoNota).toList();
        List<BigDecimal> valores = alunos.stream().map(AlunoNota::nota).filter(Objects::nonNull).toList();
        BigDecimal media = valores.isEmpty() ? null
                : valores.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(valores.size()), 2, RoundingMode.HALF_UP);

        return new NotasAvaliacaoResponse(avaliacao.getId(), avaliacao.getDescricao(), avaliacao.getTipo(),
                avaliacao.getData(), avaliacao.getBimestre(), avaliacao.getPeso(), avaliacao.getNotaMaxima(),
                turma.getId(), turma.getCodigo(), turma.getNome(), avaliacao.getDisciplinaId(),
                disciplina != null ? disciplina.getCodigo() : null, disciplina != null ? disciplina.getNome() : null,
                alunos.size(), valores.size(), alunos.size() - valores.size(), media,
                valores.stream().max(Comparator.naturalOrder()).orElse(null),
                valores.stream().min(Comparator.naturalOrder()).orElse(null), alunos);
    }

    private static AlunoNota alunoNota(LinhaNota linha) {
        return new AlunoNota(linha.matriculaId(), linha.alunoId(), linha.matriculaAluno(), linha.alunoNome(),
                linha.statusMatricula(), linha.notaId(), linha.valor(),
                linha.notaId() != null ? SituacaoNota.LANCADA : SituacaoNota.PENDENTE);
    }
}
