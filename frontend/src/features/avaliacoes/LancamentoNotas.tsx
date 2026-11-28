import { FormEvent, useEffect, useState } from 'react';
import { useFeedback } from '../../components/feedback/FeedbackProvider';
import { Button } from '../../components/ui/Button';
import { StatusBadge } from '../../components/ui/StatusBadge';
import { api, isApiProblem } from '../../services/http';
import { buscarTodasAsPaginas } from '../../services/paginas';
import type { Avaliacao, Matricula, Nota, NotaHistorico } from '../../types/escolar';

/** Matrícula da turma com a nota dela nesta avaliação (null = pendente). */
export type LinhaNota = { matricula: Matricula; nota: Nota | null };

/** Número com vírgula, sem casas fixas (8,5; 10; 7,25). */
export const formatarNota = (valor: number) => valor.toLocaleString('pt-BR', { maximumFractionDigits: 2 });

/**
 * Relaciona as notas da avaliação às matrículas da turma pelo matriculaId. Entram as matrículas
 * ATIVA (podem receber nota) e as que já têm nota, mesmo que encerradas depois (a nota continua no
 * boletim). Ordem: nome do aluno e, no empate, a matrícula mais antiga.
 */
export async function carregarLinhasNotas(avaliacao: Avaliacao, signal?: AbortSignal): Promise<LinhaNota[]> {
  const [matriculas, notas] = await Promise.all([
    buscarTodasAsPaginas<Matricula>('/matriculas', { turmaId: avaliacao.turmaId, sort: 'id,asc' }, signal),
    api.get<Nota[]>(`/avaliacoes/${avaliacao.id}/notas`, { signal })
  ]);
  const porMatricula = new Map(notas.map((nota) => [nota.matriculaId, nota]));
  return matriculas
    .filter((matricula) => matricula.status === 'ATIVA' || porMatricula.has(matricula.id))
    .map((matricula) => ({ matricula, nota: porMatricula.get(matricula.id) ?? null }))
    .sort((a, b) => a.matricula.alunoNome.localeCompare(b.matricula.alunoNome, 'pt-BR') || a.matricula.id - b.matricula.id);
}

export function SituacaoNota({ lancada }: { lancada: boolean }) {
  return lancada ? <StatusBadge tone="success">lançada</StatusBadge> : <StatusBadge tone="warning">pendente</StatusBadge>;
}

/** Correções de uma nota (GET /notas/{id}/historico), da mais antiga para a mais recente. */
export function HistoricoNota({ notaId }: { notaId: number }) {
  const [itens, setItens] = useState<NotaHistorico[] | null>(null);
  const [erro, setErro] = useState(false);
  useEffect(() => {
    const controller = new AbortController();
    api.get<NotaHistorico[]>(`/notas/${notaId}/historico`, { signal: controller.signal })
      .then(setItens)
      .catch(() => { if (!controller.signal.aborted) setErro(true); });
    return () => controller.abort();
  }, [notaId]);
  if (erro) return <p className="text-sm text-rose-700">Não foi possível carregar o histórico.</p>;
  if (!itens) return <p className="text-sm text-slate-600">Carregando histórico...</p>;
  if (!itens.length) return <p className="text-sm text-slate-600">Nenhuma correção registrada.</p>;
  return <ol className="space-y-1 text-sm text-slate-700" aria-label="Histórico de correções">{itens.map((item) => <li key={item.id}>
    <span className="font-semibold">{formatarNota(item.valorAnterior)} → {formatarNota(item.valorNovo)}</span>
    {' — '}{item.motivo}{' '}<span className="text-slate-500">({new Date(item.alteradoEm).toLocaleString('pt-BR')})</span>
  </li>)}</ol>;
}

/**
 * Lançamento e correção das notas de uma avaliação. Notas novas vão no POST em lote; notas já
 * lançadas e alteradas vão uma a uma no PUT /notas/{id}, com o motivo (fica no histórico).
 */
export function LancamentoNotas({ avaliacao, onConcluido }: { avaliacao: Avaliacao; onConcluido: () => void }) {
  const [linhas, setLinhas] = useState<LinhaNota[] | null>(null);
  const [erroCarga, setErroCarga] = useState(false);
  const [tentativa, setTentativa] = useState(0);
  const [valores, setValores] = useState<Record<number, string>>({});
  const [motivo, setMotivo] = useState('');
  const [salvando, setSalvando] = useState(false);
  const [historicoAberto, setHistoricoAberto] = useState<number | null>(null);
  const { showError, showSuccess } = useFeedback();

  useEffect(() => {
    const controller = new AbortController();
    setLinhas(null); setErroCarga(false);
    carregarLinhasNotas(avaliacao, controller.signal).then((carregadas) => {
      setLinhas(carregadas);
      setValores(Object.fromEntries(carregadas.filter((linha) => linha.nota).map((linha) => [linha.matricula.id, String(linha.nota?.valor)])));
    }).catch(() => { if (!controller.signal.aborted) setErroCarga(true); });
    return () => controller.abort();
  }, [avaliacao, tentativa]);

  const valorDe = (linha: LinhaNota) => (valores[linha.matricula.id] ?? '').trim();
  const alterada = (linha: LinhaNota) => linha.nota !== null && valorDe(linha) !== '' && Number(valorDe(linha)) !== linha.nota.valor;
  const haCorrecao = (linhas ?? []).some(alterada);

  async function salvar(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!linhas || salvando) return;
    const novas = linhas.filter((linha) => linha.nota === null && linha.matricula.status === 'ATIVA' && valorDe(linha) !== '');
    const corrigidas = linhas.filter(alterada);
    if (linhas.some((linha) => linha.nota !== null && valorDe(linha) === '')) { showError('Uma nota lançada não pode ficar em branco; corrija o valor.'); return; }
    if (!novas.length && !corrigidas.length) { showError('Nenhuma nota nova ou alterada para salvar.'); return; }
    if (corrigidas.length && !motivo.trim()) { showError('Informe o motivo da correção das notas alteradas.'); return; }
    setSalvando(true);
    try {
      if (novas.length) await api.post(`/avaliacoes/${avaliacao.id}/notas`, novas.map((linha) => ({ matriculaAluno: linha.matricula.matriculaAluno, valor: Number(valorDe(linha)) })));
      for (const linha of corrigidas) {
        try { await api.put(`/notas/${linha.nota?.id}`, { valor: Number(valorDe(linha)), motivo: motivo.trim() }); }
        catch (error) { throw new Error(`${linha.matricula.alunoNome}: ${isApiProblem(error) ? error.detail : 'não foi possível corrigir a nota.'}`); }
      }
      const partes = [novas.length ? `${novas.length} lançada(s)` : '', corrigidas.length ? `${corrigidas.length} corrigida(s)` : ''].filter(Boolean);
      showSuccess(`Notas salvas: ${partes.join(' e ')}.`);
      onConcluido();
    } catch (error) {
      showError(isApiProblem(error) ? error.detail : error instanceof Error ? error.message : 'Não foi possível salvar as notas.');
      // O que já foi gravado aparece como lançado ao recarregar
      setTentativa((valor) => valor + 1);
    } finally { setSalvando(false); }
  }

  if (erroCarga) return <div role="alert" className="text-sm text-rose-800"><p>Não foi possível carregar os alunos e as notas desta avaliação.</p><Button className="mt-3" type="button" variant="secondary" onClick={() => setTentativa((valor) => valor + 1)}>Tentar novamente</Button></div>;
  if (!linhas) return <p role="status" className="text-sm text-slate-600">Carregando alunos e notas...</p>;

  const lancadas = linhas.filter((linha) => linha.nota).length;
  return <form className="grid gap-3" onSubmit={(event) => void salvar(event)}>
    <p className="text-sm text-slate-700"><span className="font-semibold">{avaliacao.descricao}</span> · Nota máxima: <span className="font-semibold">{formatarNota(avaliacao.notaMaxima)}</span> · {lancadas} de {linhas.length} lançada(s)</p>
    {linhas.length ? <ul className="grid gap-2">{linhas.map((linha) => {
      const { matricula, nota } = linha;
      const podeEditar = nota !== null || matricula.status === 'ATIVA';
      return <li key={matricula.id} className="rounded border p-3">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <label htmlFor={`nota-${matricula.id}`} className="font-medium">{matricula.alunoNome} — {matricula.matriculaAluno}{matricula.status !== 'ATIVA' ? <span className="ml-2 text-xs text-slate-500">(matrícula {matricula.status.toLowerCase()})</span> : null}</label>
          <span className="flex items-center gap-2"><SituacaoNota lancada={nota !== null} />{alterada(linha) ? <StatusBadge tone="info">alterada</StatusBadge> : null}</span>
        </div>
        <div className="mt-2 flex flex-wrap items-center gap-3">
          <input id={`nota-${matricula.id}`} aria-label={`Nota de ${matricula.alunoNome}`} type="number" min="0" max={avaliacao.notaMaxima} step="0.01" value={valores[matricula.id] ?? ''}
            onChange={(event) => setValores((atual) => ({ ...atual, [matricula.id]: event.target.value }))} className="w-32 rounded border p-2" disabled={salvando || !podeEditar} />
          <span className="text-sm text-slate-500">de {formatarNota(avaliacao.notaMaxima)}</span>
          {nota ? <button type="button" className="text-sm font-semibold text-teal-700 underline" aria-expanded={historicoAberto === nota.id} aria-label={`Histórico da nota de ${matricula.alunoNome}`}
            onClick={() => setHistoricoAberto((atual) => atual === nota.id ? null : nota.id)}>Histórico</button> : null}
        </div>
        {nota && historicoAberto === nota.id ? <div className="mt-2 rounded bg-slate-50 p-2"><HistoricoNota notaId={nota.id} /></div> : null}
      </li>;
    })}</ul> : <p className="text-sm text-slate-600">Não há alunos com matrícula ativa nesta turma.</p>}
    {haCorrecao ? <label className="text-sm font-medium">Motivo da correção<textarea maxLength={500} value={motivo} onChange={(event) => setMotivo(event.target.value)} className="mt-1 w-full rounded border p-2" disabled={salvando} /></label> : null}
    <Button disabled={!linhas.length || salvando} type="submit">{salvando ? 'Salvando...' : 'Salvar notas'}</Button>
  </form>;
}
