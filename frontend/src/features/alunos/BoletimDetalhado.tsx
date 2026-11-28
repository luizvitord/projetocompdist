import { useCallback, useEffect, useState } from 'react';
import { Button } from '../../components/ui/Button';
import { StatusBadge } from '../../components/ui/StatusBadge';
import { api } from '../../services/http';
import type { AvaliacaoDoAluno, Boletim, BoletimDetalhado as Detalhado } from '../../types/escolar';

const nota = (valor: number | null | undefined) => valor === null || valor === undefined ? '—' : valor.toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const numero = (valor: number) => valor.toLocaleString('pt-BR', { maximumFractionDigits: 2 });
const dataBr = (iso: string) => new Date(`${iso}T00:00:00`).toLocaleDateString('pt-BR');
const TIPOS: Record<string, string> = { PROVA: 'Prova', TRABALHO: 'Trabalho', ATIVIDADE: 'Atividade', RECUPERACAO: 'Recuperação' };
const SITUACOES: Record<string, string> = { CURSANDO: 'Cursando', APROVADO: 'Aprovado', REPROVADO_POR_NOTA: 'Reprovado por nota', REPROVADO_POR_FALTA: 'Reprovado por falta' };

type Bimestre = { bimestre: number; media: number | null; pendentes: number; avaliacoes: AvaliacaoDoAluno[] };
type Disciplina = { disciplinaId: number; nome: string; mediaAnual: number | null; situacao: string | null; bimestres: Bimestre[] };

/**
 * Junta o boletim (médias do bimestre e anual, situação) com as avaliações de cada bimestre e a nota
 * do aluno em cada uma. Entram as disciplinas das duas respostas, na ordem do boletim.
 */
export function montarBoletimDetalhado(boletim: Boletim, detalhado: Detalhado): Disciplina[] {
  const avaliacoes = new Map(detalhado.disciplinas.map((d) => [d.disciplinaId, d]));
  const ids = [...boletim.disciplinas.map((d) => d.disciplinaId), ...detalhado.disciplinas.map((d) => d.disciplinaId)];
  return [...new Set(ids)].map((disciplinaId) => {
    const resumo = boletim.disciplinas.find((d) => d.disciplinaId === disciplinaId);
    const notas = avaliacoes.get(disciplinaId);
    const numeros = [...new Set([...(resumo?.bimestres ?? []).filter((b) => b.media !== null || b.avaliacoesPendentes > 0).map((b) => b.bimestre), ...(notas?.bimestres ?? []).map((b) => b.bimestre)])].sort((a, b) => a - b);
    return {
      disciplinaId,
      nome: resumo?.nome ?? notas?.nome ?? `Disciplina #${disciplinaId}`,
      mediaAnual: resumo?.mediaAnual ?? null,
      situacao: resumo?.situacao ?? null,
      bimestres: numeros.map((numeroBimestre) => {
        const doBoletim = resumo?.bimestres.find((b) => b.bimestre === numeroBimestre);
        const doDetalhado = notas?.bimestres.find((b) => b.bimestre === numeroBimestre);
        return { bimestre: numeroBimestre, media: doBoletim?.media ?? null, pendentes: doDetalhado?.pendentes ?? doBoletim?.avaliacoesPendentes ?? 0, avaliacoes: doDetalhado?.avaliacoes ?? [] };
      })
    };
  });
}

/** Boletim detalhado do aluno: por disciplina e bimestre, cada avaliação com a nota, a média do bimestre e a anual. */
export function BoletimDetalhado({ alunoId, anoLetivo, titulo }: { alunoId: string | number; anoLetivo: number; titulo?: string }) {
  const [dados, setDados] = useState<{ disciplinas: Disciplina[]; mediaAprovacao: number; situacao: string } | null>(null);
  const [estado, setEstado] = useState<'loading' | 'ready' | 'error'>('loading');
  const carregar = useCallback((signal?: AbortSignal) => {
    setEstado('loading');
    Promise.all([
      api.get<Boletim>(`/alunos/${alunoId}/boletim`, { query: { anoLetivo }, signal }),
      api.get<Detalhado>(`/alunos/${alunoId}/notas`, { query: { anoLetivo }, signal })
    ]).then(([boletim, detalhado]) => {
      setDados({ disciplinas: montarBoletimDetalhado(boletim, detalhado), mediaAprovacao: boletim.mediaAprovacao, situacao: boletim.situacao });
      setEstado('ready');
    }).catch(() => { if (!signal?.aborted) setEstado('error'); });
  }, [alunoId, anoLetivo]);
  useEffect(() => {
    const controller = new AbortController();
    carregar(controller.signal);
    return () => controller.abort();
  }, [carregar]);

  return <section aria-label={titulo ?? `Boletim detalhado ${anoLetivo}`}>
    <h2 className="font-bold text-navy">{titulo ?? `Boletim detalhado ${anoLetivo}`}</h2>
    {estado === 'loading' ? <p className="mt-2 text-sm text-slate-600">Carregando notas...</p> : null}
    {estado === 'error' ? <div className="mt-2 text-sm text-slate-600"><p>Não foi possível carregar as notas agora.</p><Button className="mt-2" variant="secondary" type="button" onClick={() => carregar()}>Tentar novamente</Button></div> : null}
    {estado === 'ready' && dados ? <div className="mt-3 space-y-4">
      <p className="text-sm text-slate-600">Situação anual: <span className="font-semibold">{SITUACOES[dados.situacao] ?? dados.situacao}</span> · média para aprovação {numero(dados.mediaAprovacao)} · notas convertidas para 0 a 10 nas médias</p>
      {dados.disciplinas.length ? dados.disciplinas.map((disciplina) => <article key={disciplina.disciplinaId} aria-label={disciplina.nome} className="rounded-lg border border-slate-200 p-3">
        <header className="flex flex-wrap items-baseline justify-between gap-2">
          <h3 className="font-semibold text-slate-900">{disciplina.nome}</h3>
          <p className="text-sm">Média anual: <span className="font-bold text-navy">{nota(disciplina.mediaAnual)}</span>{disciplina.situacao ? <span className="ml-2 text-slate-500">({SITUACOES[disciplina.situacao] ?? disciplina.situacao})</span> : null}</p>
        </header>
        {disciplina.bimestres.length ? disciplina.bimestres.map((bimestre) => <div key={bimestre.bimestre} className="mt-3">
          <p className="text-sm font-medium text-slate-700">{bimestre.bimestre}º bimestre · média {nota(bimestre.media)}{bimestre.pendentes ? ` · ${bimestre.pendentes} pendente(s)` : ''}</p>
          {bimestre.avaliacoes.length ? <div className="mt-1 overflow-x-auto"><table className="min-w-full divide-y divide-slate-200 text-left text-sm">
            <thead className="bg-slate-50 text-xs uppercase text-slate-500"><tr>{['Avaliação', 'Tipo', 'Data', 'Peso', 'Nota'].map((coluna) => <th key={coluna} scope="col" className="px-3 py-2">{coluna}</th>)}</tr></thead>
            <tbody className="divide-y divide-slate-100">{bimestre.avaliacoes.map((avaliacao) => <tr key={avaliacao.avaliacaoId}>
              <td className="px-3 py-2">{avaliacao.descricao}</td>
              <td className="px-3 py-2">{TIPOS[avaliacao.tipo] ?? avaliacao.tipo}</td>
              <td className="px-3 py-2">{dataBr(avaliacao.data)}</td>
              <td className="px-3 py-2">{numero(avaliacao.peso)}</td>
              <td className="px-3 py-2">{avaliacao.nota === null ? <StatusBadge tone="warning">pendente</StatusBadge> : <span><span className="font-semibold">{numero(avaliacao.nota)}</span> de {numero(avaliacao.notaMaxima)}</span>}</td>
            </tr>)}</tbody>
          </table></div> : <p className="text-sm text-slate-500">Nenhuma avaliação neste bimestre.</p>}
        </div>) : <p className="mt-2 text-sm text-slate-500">Nenhuma avaliação lançada ainda.</p>}
      </article>) : <p className="text-sm text-slate-600">Nenhuma disciplina no ano letivo.</p>}
    </div> : null}
  </section>;
}
