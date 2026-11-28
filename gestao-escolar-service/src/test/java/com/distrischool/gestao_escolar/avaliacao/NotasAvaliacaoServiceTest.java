package com.distrischool.gestao_escolar.avaliacao;

import com.distrischool.gestao_escolar.avaliacao.NotasAvaliacaoRepository.LinhaNota;
import com.distrischool.gestao_escolar.avaliacao.NotasAvaliacaoService.NotasAvaliacaoResponse;
import com.distrischool.gestao_escolar.avaliacao.NotasAvaliacaoService.SituacaoNota;
import com.distrischool.gestao_escolar.matricula.StatusMatricula;
import com.distrischool.gestao_escolar.turma.TurmaDisciplinaReplica;
import com.distrischool.gestao_escolar.turma.TurmaReplica;
import com.distrischool.gestao_escolar.turma.TurmaReplicaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NotasAvaliacaoServiceTest {

    private final AvaliacaoService avaliacaoService = mock(AvaliacaoService.class);
    private final TurmaReplicaService turmaReplicaService = mock(TurmaReplicaService.class);
    private final NotasAvaliacaoRepository repository = mock(NotasAvaliacaoRepository.class);
    private final NotasAvaliacaoService service = new NotasAvaliacaoService(avaliacaoService, turmaReplicaService, repository);

    @BeforeEach
    void avaliacao() {
        Avaliacao avaliacao = new Avaliacao();
        avaliacao.setId(5L);
        avaliacao.setTurmaId(1L);
        avaliacao.setDisciplinaId(3L);
        avaliacao.setBimestre(1);
        avaliacao.setTipo(TipoAvaliacao.PROVA);
        avaliacao.setDescricao("Prova 1");
        avaliacao.setPeso(BigDecimal.ONE);
        avaliacao.setNotaMaxima(new BigDecimal("10.00"));
        avaliacao.setData(LocalDate.of(2026, 3, 10));
        when(avaliacaoService.obter(5L)).thenReturn(avaliacao);
        TurmaReplica turma = new TurmaReplica(1L);
        turma.setCodigo("9A");
        turma.setNome("9º Ano A");
        TurmaDisciplinaReplica oferta = new TurmaDisciplinaReplica(turma, 3L);
        oferta.setCodigo("MAT");
        oferta.setNome("Matemática");
        turma.getDisciplinas().add(oferta);
        when(turmaReplicaService.obter(1L)).thenReturn(turma);
    }

    private static LinhaNota linha(long matriculaId, String nome, Long notaId, String valor) {
        return new LinhaNota(matriculaId, matriculaId * 10, "202600000" + matriculaId, nome, StatusMatricula.ATIVA, notaId,
                valor == null ? null : new BigDecimal(valor));
    }

    @Test
    void mediaMaiorEMenorSoDasNotasLancadas() {
        when(repository.notasDaAvaliacao(5L, 1L)).thenReturn(List.of(
                linha(1, "Ana", 40L, "9.00"), linha(2, "Bruno", null, null), linha(3, "Caio", 41L, "4.50"), linha(4, "Duda", 42L, "6.00")));

        NotasAvaliacaoResponse r = service.gerar(5L);

        assertThat(r.totalAlunos()).isEqualTo(4);
        assertThat(r.lancadas()).isEqualTo(3);
        assertThat(r.pendentes()).isEqualTo(1);
        assertThat(r.media()).isEqualByComparingTo("6.50");
        assertThat(r.maiorNota()).isEqualByComparingTo("9.00");
        assertThat(r.menorNota()).isEqualByComparingTo("4.50");
        assertThat(r.disciplinaNome()).isEqualTo("Matemática");
        assertThat(r.turmaCodigo()).isEqualTo("9A");
        assertThat(r.alunos()).extracting(NotasAvaliacaoService.AlunoNota::situacao)
                .containsExactly(SituacaoNota.LANCADA, SituacaoNota.PENDENTE, SituacaoNota.LANCADA, SituacaoNota.LANCADA);
    }

    @Test
    void semNotasOResumoFicaVazio() {
        when(repository.notasDaAvaliacao(5L, 1L)).thenReturn(List.of(linha(1, "Ana", null, null)));

        NotasAvaliacaoResponse r = service.gerar(5L);

        assertThat(r.lancadas()).isZero();
        assertThat(r.media()).isNull();
        assertThat(r.maiorNota()).isNull();
        assertThat(r.menorNota()).isNull();
    }
}
