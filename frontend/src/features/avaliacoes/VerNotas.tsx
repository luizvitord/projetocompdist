import { useEffect, useState } from 'react';
import { useFeedback } from '../../components/feedback/FeedbackProvider';
import { Button } from '../../components/ui/Button';
import { salvarArquivo } from '../../services/download';
import { api, isApiProblem } from '../../services/http';
import type { Avaliacao, NotasAvaliacao } from '../../types/escolar';
import { formatarNota, SituacaoNota } from './LancamentoNotas';

const valorOuTraco = (valor: number | null) => valor === null ? '—' : formatarNota(valor);

/**
 * Notas de uma avaliação, só leitura (ADMIN e PROFESSOR): cada aluno com a nota ou pendente, a média,
 * a maior e a menor nota, e a exportação em CSV e PDF.
 */
export function VerNotas({ avaliacao }: { avaliacao: Avaliacao }) {
  const [dados, setDados] = useState<NotasAvaliacao | null>(null);
  const [erro, setErro] = useState('');
  const [tentativa, setTentativa] = useState(0);
  const [exportando, setExportando] = useState<'csv' | 'pdf' | null>(null);
  const { showError } = useFeedback();
  const caminho = `/avaliacoes/${avaliacao.id}/notas/relatorio`;

  useEffect(() => {
    const controller = new AbortController();
    setDados(null); setErro('');
    api.get<NotasAvaliacao>(caminho, { query: { formato: 'json' }, signal: controller.signal })
      .then(setDados)
      .catch((error: unknown) => { if (!controller.signal.aborted) setErro(isApiProblem(error) ? error.detail : 'Não foi possível carregar as notas.'); });
    return () => controller.abort();
  }, [caminho, tentativa]);

  async function exportar(formato: 'csv' | 'pdf') {
    setExportando(formato);
    try { salvarArquivo(await api.download(caminho, { query: { formato } })); }
    catch (error) { showError(isApiProblem(error) ? error.detail : 'Não foi possível exportar as notas.'); }
    finally { setExportando(null); }
  }

  if (erro) return <div role="alert" className="text-sm text-rose-800"><p>{erro}</p><Button className="mt-3" type="button" variant="secondary" onClick={() => setTentativa((valor) => valor + 1)}>Tentar novamente</Button></div>;
  if (!dados) return <p role="status" className="text-sm text-slate-600">Carregando notas...</p>;

  const resumo: [string, string][] = [
    ['Nota máxima', formatarNota(dados.notaMaxima)], ['Lançadas', `${dados.lancadas} de ${dados.totalAlunos}`],
    ['Média', valorOuTraco(dados.media)], ['Maior nota', valorOuTraco(dados.maiorNota)], ['Menor nota', valorOuTraco(dados.menorNota)]
  ];
  return <div className="space-y-4">
    <p className="text-sm text-slate-700"><span className="font-semibold">{dados.descricao}</span> · {dados.turmaCodigo} · {dados.disciplinaNome ?? `Disciplina #${dados.disciplinaId}`} · {dados.bimestre}º bimestre</p>
    <dl className="grid grid-cols-2 gap-2 sm:grid-cols-5" aria-label="Resumo das notas">{resumo.map(([rotulo, valor]) => <div key={rotulo} className="rounded-lg bg-slate-50 p-2">
      <dt className="text-xs uppercase text-slate-500">{rotulo}</dt><dd className="font-bold text-navy">{valor}</dd>
    </div>)}</dl>
    <div className="flex flex-wrap gap-2" role="group" aria-label="Exportar notas">
      <Button variant="secondary" type="button" disabled={exportando !== null} onClick={() => void exportar('csv')}>{exportando === 'csv' ? 'Exportando...' : 'Exportar CSV'}</Button>
      <Button variant="secondary" type="button" disabled={exportando !== null} onClick={() => void exportar('pdf')}>{exportando === 'pdf' ? 'Exportando...' : 'Exportar PDF'}</Button>
    </div>
    {dados.alunos.length ? <div className="overflow-x-auto"><table className="min-w-full divide-y divide-slate-200 text-left text-sm">
      <thead className="bg-slate-50 text-xs uppercase text-slate-500"><tr>{['Aluno', 'Matrícula', 'Nota', 'Nota máxima', 'Situação'].map((coluna) => <th key={coluna} scope="col" className="px-3 py-2">{coluna}</th>)}</tr></thead>
      <tbody className="divide-y divide-slate-100">{dados.alunos.map((aluno) => <tr key={aluno.matriculaId}>
        <td className="px-3 py-2">{aluno.alunoNome}{aluno.statusMatricula !== 'ATIVA' ? <span className="ml-1 text-xs text-slate-500">(matrícula {aluno.statusMatricula.toLowerCase()})</span> : null}</td>
        <td className="px-3 py-2">{aluno.matriculaAluno}</td>
        <td className="px-3 py-2 font-semibold">{valorOuTraco(aluno.nota)}</td>
        <td className="px-3 py-2">{formatarNota(dados.notaMaxima)}</td>
        <td className="px-3 py-2"><SituacaoNota lancada={aluno.situacao === 'LANCADA'} /></td>
      </tr>)}</tbody>
    </table></div> : <p className="text-sm text-slate-600">Nenhum aluno com matrícula ativa nesta turma.</p>}
  </div>;
}
