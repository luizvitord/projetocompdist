package com.distrischool.gestao_escolar.avaliacao;

import com.distrischool.gestao_escolar.matricula.StatusMatricula;

import java.util.Collection;

/**
 * Situação no boletim a partir do status da matrícula atual do aluno no ano (a mais recente),
 * sem dependência do Spring:
 * <ul>
 *   <li>{@code ATIVA}: {@code CURSANDO} (médias parciais);</li>
 *   <li>{@code CONCLUIDA}: {@code REPROVADO_POR_FALTA} se a frequência geral estiver abaixo do
 *       mínimo; senão {@code APROVADO} se todas as disciplinas atingirem a média mínima; senão
 *       {@code REPROVADO_POR_NOTA};</li>
 *   <li>{@code TRANCADA}, {@code CANCELADA} e {@code TRANSFERIDA} (saída para outra escola):
 *       {@code TRANCADO}, {@code CANCELADO} e {@code TRANSFERIDO}.</li>
 * </ul>
 */
public final class RegrasAprovacao {

    private RegrasAprovacao() {
    }

    public static SituacaoBoletim situacaoGeral(StatusMatricula statusAtual, boolean frequenciaGeralAbaixoDoMinimo,
                                                Collection<Boolean> disciplinasAtingiramAMedia) {
        if (statusAtual != StatusMatricula.CONCLUIDA) {
            return semConclusao(statusAtual);
        }
        if (frequenciaGeralAbaixoDoMinimo) {
            return SituacaoBoletim.REPROVADO_POR_FALTA;
        }
        boolean todas = !disciplinasAtingiramAMedia.isEmpty()
                && disciplinasAtingiramAMedia.stream().allMatch(Boolean::booleanValue);
        return todas ? SituacaoBoletim.APROVADO : SituacaoBoletim.REPROVADO_POR_NOTA;
    }

    /** A mesma regra aplicada a uma disciplina: a frequência considerada continua sendo a geral. */
    public static SituacaoBoletim situacaoDisciplina(StatusMatricula statusAtual, boolean frequenciaGeralAbaixoDoMinimo,
                                                     boolean atingiuAMedia) {
        if (statusAtual != StatusMatricula.CONCLUIDA) {
            return semConclusao(statusAtual);
        }
        if (frequenciaGeralAbaixoDoMinimo) {
            return SituacaoBoletim.REPROVADO_POR_FALTA;
        }
        return atingiuAMedia ? SituacaoBoletim.APROVADO : SituacaoBoletim.REPROVADO_POR_NOTA;
    }

    /** Classificação de um aluno numa disciplina para o relatório de desempenho da turma. */
    public enum Desempenho {
        APROVADO, EM_RECUPERACAO, REPROVADO, SEM_NOTAS
    }

    /**
     * Desempenho de um aluno numa disciplina, a partir da mesma regra do boletim
     * ({@link #situacaoDisciplina}). Com a matrícula concluída, vale a situação final (aprovado ou
     * reprovado, por nota ou por falta). Com a matrícula em curso, a situação é parcial: a média
     * atual atingindo a mínima conta como aprovado; abaixo dela, em recuperação (ainda pode
     * recuperar). Sem nenhuma nota lançada, sem notas.
     */
    public static Desempenho desempenho(StatusMatricula statusAtual, boolean frequenciaGeralAbaixoDoMinimo,
                                        boolean temMedia, boolean atingiuAMedia) {
        if (!temMedia) {
            return Desempenho.SEM_NOTAS;
        }
        if (statusAtual == StatusMatricula.CONCLUIDA) {
            return situacaoDisciplina(statusAtual, frequenciaGeralAbaixoDoMinimo, atingiuAMedia) == SituacaoBoletim.APROVADO
                    ? Desempenho.APROVADO : Desempenho.REPROVADO;
        }
        return atingiuAMedia ? Desempenho.APROVADO : Desempenho.EM_RECUPERACAO;
    }

    private static SituacaoBoletim semConclusao(StatusMatricula statusAtual) {
        return switch (statusAtual) {
            case ATIVA -> SituacaoBoletim.CURSANDO;
            case TRANCADA -> SituacaoBoletim.TRANCADO;
            case CANCELADA -> SituacaoBoletim.CANCELADO;
            case TRANSFERIDA -> SituacaoBoletim.TRANSFERIDO;
            case CONCLUIDA -> throw new IllegalStateException();
        };
    }
}
