package com.distrischool.gestao_escolar.avaliacao;

import com.distrischool.gestao_escolar.aluno.AlunoService;
import com.distrischool.gestao_escolar.avaliacao.BoletimDetalhadoRepository.LinhaAvaliacao;
import com.distrischool.gestao_escolar.common.RecursoNaoEncontradoException;
import com.distrischool.gestao_escolar.matricula.MatriculaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Boletim detalhado ({@code GET /api/alunos/{alunoId}/notas?anoLetivo=}): por disciplina e bimestre, cada
 * avaliação com a nota do aluno ou pendente. As médias continuam no boletim
 * ({@code GET /api/alunos/{alunoId}/boletim}), que não muda; o frontend junta os dois.
 */
@Service
@RequiredArgsConstructor
public class BoletimDetalhadoService {

    private final AlunoService alunoService;
    private final MatriculaRepository matriculaRepository;
    private final BoletimDetalhadoRepository repository;

    public record AvaliacaoNota(Long avaliacaoId, Long turmaId, String turmaCodigo, String descricao, TipoAvaliacao tipo,
                                LocalDate data, BigDecimal peso, BigDecimal notaMaxima, Long notaId, BigDecimal nota,
                                SituacaoNota situacao) {
    }

    public record Bimestre(int bimestre, long totalAvaliacoes, long lancadas, long pendentes, List<AvaliacaoNota> avaliacoes) {
    }

    public record Disciplina(Long disciplinaId, String codigo, String nome, List<Bimestre> bimestres) {
    }

    /** Só as disciplinas com alguma avaliação no ano; os bimestres sem avaliação ficam de fora. */
    public record BoletimDetalhadoResponse(Long alunoId, Integer anoLetivo, List<Disciplina> disciplinas) {
    }

    @Transactional(readOnly = true)
    public BoletimDetalhadoResponse gerar(Long alunoId, Integer anoLetivo) {
        alunoService.obter(alunoId);
        // Mesma resposta do boletim para um ano sem matrícula
        if (matriculaRepository.findByAlunoIdAndAnoLetivoOrderByIdAsc(alunoId, anoLetivo).isEmpty()) {
            throw new RecursoNaoEncontradoException("Matrícula do aluno " + alunoId + " no ano letivo", anoLetivo);
        }

        Map<Long, Disciplina> disciplinas = new LinkedHashMap<>();
        Map<Long, Map<Integer, Bimestre>> bimestres = new LinkedHashMap<>();
        for (LinhaAvaliacao linha : repository.avaliacoesDoAluno(alunoId, anoLetivo)) {
            disciplinas.computeIfAbsent(linha.disciplinaId(),
                    id -> new Disciplina(id, linha.disciplinaCodigo(), linha.disciplinaNome(), new ArrayList<>()));
            Bimestre bimestre = bimestres.computeIfAbsent(linha.disciplinaId(), id -> new LinkedHashMap<>())
                    .computeIfAbsent(linha.bimestre(), b -> {
                        Bimestre novo = new Bimestre(b, linha.avaliacoesNoBimestre(), linha.lancadasNoBimestre(),
                                linha.avaliacoesNoBimestre() - linha.lancadasNoBimestre(), new ArrayList<>());
                        disciplinas.get(linha.disciplinaId()).bimestres().add(novo);
                        return novo;
                    });
            bimestre.avaliacoes().add(new AvaliacaoNota(linha.avaliacaoId(), linha.turmaId(), linha.turmaCodigo(),
                    linha.descricao(), linha.tipo(), linha.data(), linha.peso(), linha.notaMaxima(), linha.notaId(),
                    linha.valor(), linha.notaId() != null ? SituacaoNota.LANCADA : SituacaoNota.PENDENTE));
        }
        return new BoletimDetalhadoResponse(alunoId, anoLetivo, List.copyOf(disciplinas.values()));
    }
}
