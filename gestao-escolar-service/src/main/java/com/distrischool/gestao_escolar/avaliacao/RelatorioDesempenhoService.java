package com.distrischool.gestao_escolar.avaliacao;

import com.distrischool.gestao_escolar.avaliacao.CalculoMedias.NotaAvaliacao;
import com.distrischool.gestao_escolar.avaliacao.CalculoMedias.ResultadoDisciplina;
import com.distrischool.gestao_escolar.avaliacao.RegrasAprovacao.Desempenho;
import com.distrischool.gestao_escolar.frequencia.CalculoFrequencia;
import com.distrischool.gestao_escolar.frequencia.RegistroFrequenciaRepository;
import com.distrischool.gestao_escolar.frequencia.ResumoFrequencia;
import com.distrischool.gestao_escolar.matricula.Matricula;
import com.distrischool.gestao_escolar.matricula.MatriculaRepository;
import com.distrischool.gestao_escolar.matricula.StatusMatricula;
import com.distrischool.gestao_escolar.turma.TurmaDisciplinaReplica;
import com.distrischool.gestao_escolar.turma.TurmaReplica;
import com.distrischool.gestao_escolar.turma.TurmaReplicaService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Desempenho de uma turma por disciplina: média da turma, maior e menor média, aprovados, em
 * recuperação e reprovados.
 * <p>
 * A média de cada aluno vem de {@link CalculoMedias} e a classificação de {@link RegrasAprovacao}, as
 * mesmas regras do boletim (nada é recalculado à parte). As notas e as avaliações da turma são lidas
 * em duas consultas e a frequência por matrícula vem agregada do banco ({@code GROUP BY}); o resumo
 * por disciplina é feito sobre as médias calculadas, porque a média ponderada com recuperação não é
 * uma agregação de SQL.
 */
@Service
@RequiredArgsConstructor
public class RelatorioDesempenhoService {

    /** Matrículas que contam: quem está ou esteve na turma até o fim (sem canceladas e transferidas). */
    static final Set<StatusMatricula> CONSIDERADAS = EnumSet.of(StatusMatricula.ATIVA, StatusMatricula.TRANCADA,
            StatusMatricula.CONCLUIDA);

    private final TurmaReplicaService turmaReplicaService;
    private final MatriculaRepository matriculaRepository;
    private final AvaliacaoRepository avaliacaoRepository;
    private final NotaRepository notaRepository;
    private final RegistroFrequenciaRepository registroFrequenciaRepository;
    private final CalculoMedias calculoMedias;
    private final CalculoFrequencia calculoFrequencia;

    public record DesempenhoDisciplina(Long disciplinaId, String codigo, String nome, int alunos, int comMedia,
                                       BigDecimal mediaTurma, BigDecimal maiorMedia, BigDecimal menorMedia,
                                       int aprovados, int emRecuperacao, int reprovados, int semNotas) {
    }

    public record DesempenhoResponse(Long turmaId, String turmaCodigo, String turmaNome, Integer anoLetivo,
                                     BigDecimal mediaAprovacao, List<DesempenhoDisciplina> disciplinas) {
    }

    @Transactional(readOnly = true)
    public DesempenhoResponse gerar(Long turmaId, Long disciplinaId) {
        TurmaReplica turma = turmaReplicaService.obter(turmaId);
        List<Matricula> matriculas = matriculaRepository.findByTurmaIdAndStatusIn(turmaId, CONSIDERADAS);
        List<Long> matriculaIds = matriculas.stream().map(Matricula::getId).toList();

        List<Avaliacao> avaliacoes = avaliacaoRepository.findByTurmaIdIn(List.of(turmaId)).stream()
                .filter(a -> disciplinaId == null || a.getDisciplinaId().equals(disciplinaId))
                .toList();
        Map<Long, Map<Long, BigDecimal>> notaPorMatriculaEAvaliacao = new HashMap<>();
        if (!matriculaIds.isEmpty()) {
            notaRepository.findByMatriculaIdIn(matriculaIds).forEach(n -> notaPorMatriculaEAvaliacao
                    .computeIfAbsent(n.getMatriculaId(), id -> new HashMap<>()).put(n.getAvaliacao().getId(), n.getValor()));
        }
        Map<Long, Boolean> frequenciaAbaixo = frequenciaAbaixoDoMinimo(matriculaIds);

        // Disciplinas ofertadas hoje e as que têm avaliações na turma
        Map<Long, TurmaDisciplinaReplica> ofertas = new LinkedHashMap<>();
        turma.getDisciplinas().stream()
                .filter(d -> !d.isRemovida() || avaliacoes.stream().anyMatch(a -> a.getDisciplinaId().equals(d.getId().getDisciplinaId())))
                .filter(d -> disciplinaId == null || d.getId().getDisciplinaId().equals(disciplinaId))
                .forEach(d -> ofertas.put(d.getId().getDisciplinaId(), d));
        avaliacoes.forEach(a -> ofertas.putIfAbsent(a.getDisciplinaId(), null));

        List<DesempenhoDisciplina> disciplinas = new ArrayList<>();
        ofertas.forEach((id, oferta) -> {
            List<Avaliacao> daDisciplina = avaliacoes.stream().filter(a -> a.getDisciplinaId().equals(id)).toList();
            Map<Desempenho, Integer> contagem = new EnumMap<>(Desempenho.class);
            List<BigDecimal> medias = new ArrayList<>();
            for (Matricula matricula : matriculas) {
                Map<Long, BigDecimal> notas = notaPorMatriculaEAvaliacao.getOrDefault(matricula.getId(), Map.of());
                List<NotaAvaliacao> entrada = daDisciplina.stream()
                        .map(a -> new NotaAvaliacao(a.getBimestre(), a.getTipo(), a.getPeso(), a.getNotaMaxima(), notas.get(a.getId())))
                        .toList();
                ResultadoDisciplina resultado = calculoMedias.calcular(entrada);
                if (resultado.mediaAnual() != null) {
                    medias.add(resultado.mediaAnual());
                }
                Desempenho desempenho = RegrasAprovacao.desempenho(matricula.getStatus(),
                        frequenciaAbaixo.getOrDefault(matricula.getId(), false), resultado.mediaAnual() != null,
                        resultado.atingiuMedia());
                contagem.merge(desempenho, 1, Integer::sum);
            }
            disciplinas.add(new DesempenhoDisciplina(id, oferta != null ? oferta.getCodigo() : null,
                    oferta != null ? oferta.getNome() : "disciplina #" + id, matriculas.size(), medias.size(),
                    media(medias), medias.stream().max(BigDecimal::compareTo).orElse(null),
                    medias.stream().min(BigDecimal::compareTo).orElse(null),
                    contagem.getOrDefault(Desempenho.APROVADO, 0), contagem.getOrDefault(Desempenho.EM_RECUPERACAO, 0),
                    contagem.getOrDefault(Desempenho.REPROVADO, 0), contagem.getOrDefault(Desempenho.SEM_NOTAS, 0)));
        });
        disciplinas.sort((a, b) -> Objects.compare(a.codigo(), b.codigo(),
                java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
        return new DesempenhoResponse(turma.getId(), turma.getCodigo(), turma.getNome(), turma.getAnoLetivo(),
                calculoMedias.getMediaAprovacao(), disciplinas);
    }

    /** Frequência geral de cada matrícula (todas as disciplinas), agregada no banco. */
    private Map<Long, Boolean> frequenciaAbaixoDoMinimo(List<Long> matriculaIds) {
        if (matriculaIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, long[]> somas = new HashMap<>();
        registroFrequenciaRepository.contarPorMatriculaEDisciplina(matriculaIds).forEach(c -> {
            long[] soma = somas.computeIfAbsent(c.matriculaId(), id -> new long[3]);
            soma[0] += c.presencas();
            soma[1] += c.faltas();
            soma[2] += c.atrasos();
        });
        Map<Long, Boolean> abaixo = new HashMap<>();
        somas.forEach((id, s) -> {
            ResumoFrequencia resumo = calculoFrequencia.resumir(s[0], s[1], s[2]);
            abaixo.put(id, resumo.abaixoDoMinimo());
        });
        return abaixo;
    }

    private static BigDecimal media(List<BigDecimal> valores) {
        if (valores.isEmpty()) {
            return null;
        }
        return valores.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(valores.size()), 2, RoundingMode.HALF_UP);
    }
}
