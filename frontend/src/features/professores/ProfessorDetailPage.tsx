import { useEffect, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import { useFeedback } from '../../components/feedback/FeedbackProvider';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { salvarArquivo } from '../../services/download';
import { api, isApiProblem } from '../../services/http';
import type { Professor } from '../../types/administrativo';
import type { Horario, RelatorioProfessor } from '../../types/grade';
import { gradeApi } from '../grade/gradeApi';
import { GradeSemanal } from '../grade/GradeSemanal';

type Estado = 'loading' | 'ready' | 'error';

function Agenda({ professorId, anoLetivo }: { professorId: string; anoLetivo: number }) {
  const [horarios, setHorarios] = useState<Horario[]>([]);
  const [estado, setEstado] = useState<Estado>('loading');
  useEffect(() => {
    const controller = new AbortController();
    setEstado('loading');
    gradeApi.doProfessor(professorId, anoLetivo, controller.signal)
      .then((lista) => { setHorarios(lista); setEstado('ready'); })
      .catch(() => { if (!controller.signal.aborted) setEstado('error'); });
    return () => controller.abort();
  }, [professorId, anoLetivo]);
  if (estado === 'loading') return <p role="status">Carregando agenda...</p>;
  if (estado === 'error') return <p role="alert" className="rounded-lg bg-rose-50 p-3 text-rose-800">Não foi possível carregar a agenda.</p>;
  return <GradeSemanal horarios={horarios} detalhe="turma" vazio={`Nenhuma aula na grade de ${anoLetivo}.`} />;
}

function Relatorio({ professorId, anoLetivo }: { professorId: string; anoLetivo: number }) {
  const [relatorio, setRelatorio] = useState<RelatorioProfessor | null>(null);
  const [estado, setEstado] = useState<Estado>('loading');
  const [exportando, setExportando] = useState<'csv' | 'pdf' | null>(null);
  const { showError } = useFeedback();
  useEffect(() => {
    const controller = new AbortController();
    setEstado('loading');
    gradeApi.relatorio(professorId, anoLetivo, controller.signal)
      .then((dados) => { setRelatorio(dados); setEstado('ready'); })
      .catch(() => { if (!controller.signal.aborted) setEstado('error'); });
    return () => controller.abort();
  }, [professorId, anoLetivo]);

  async function exportar(formato: 'csv' | 'pdf') {
    setExportando(formato);
    try {
      salvarArquivo(await gradeApi.exportarRelatorio(professorId, anoLetivo, formato));
    } catch (error) {
      showError(isApiProblem(error) ? error.detail : 'Não foi possível exportar o relatório.');
    } finally {
      setExportando(null);
    }
  }

  if (estado === 'loading') return <p role="status">Carregando relatório...</p>;
  if (estado === 'error' || !relatorio) return <p role="alert" className="rounded-lg bg-rose-50 p-3 text-rose-800">Não foi possível carregar o relatório.</p>;
  return <div className="space-y-4">
    <dl className="grid gap-3 sm:grid-cols-3">
      <div className="rounded-lg bg-slate-50 p-3"><dt className="text-xs uppercase text-slate-500">Turmas</dt><dd className="text-xl font-bold text-navy">{relatorio.totalTurmas}</dd></div>
      <div className="rounded-lg bg-slate-50 p-3"><dt className="text-xs uppercase text-slate-500">Aulas por semana</dt><dd className="text-xl font-bold text-navy">{relatorio.aulasPorSemana}</dd></div>
      <div className="rounded-lg bg-slate-50 p-3"><dt className="text-xs uppercase text-slate-500">Carga horária semanal</dt><dd className="text-xl font-bold text-navy">{relatorio.cargaHorariaSemanal}</dd></div>
    </dl>
    <div className="flex flex-wrap gap-2">
      <Button variant="secondary" disabled={exportando !== null} onClick={() => void exportar('csv')}>{exportando === 'csv' ? 'Exportando...' : 'Exportar CSV'}</Button>
      <Button variant="secondary" disabled={exportando !== null} onClick={() => void exportar('pdf')}>{exportando === 'pdf' ? 'Exportando...' : 'Exportar PDF'}</Button>
    </div>
    {relatorio.ofertas.length === 0
      ? <p className="text-sm text-slate-600">Nenhuma disciplina atribuída em {anoLetivo}.</p>
      : <div className="overflow-x-auto"><table className="min-w-full divide-y divide-slate-200 text-left text-sm">
        <thead className="bg-slate-50 text-xs uppercase text-slate-500"><tr><th className="px-3 py-2">Turma</th><th className="px-3 py-2">Disciplina</th><th className="px-3 py-2">Aulas por semana</th><th className="px-3 py-2">Carga semanal</th></tr></thead>
        <tbody className="divide-y divide-slate-100">{relatorio.ofertas.map((oferta) => <tr key={`${oferta.turmaId}-${oferta.disciplinaId}`}>
          <td className="px-3 py-2"><Link className="font-medium text-teal-700" to={`/turmas/${oferta.turmaId}?aba=grade`}>{oferta.turmaCodigo}</Link> · {oferta.turmaNome}</td>
          <td className="px-3 py-2">{oferta.disciplinaNome}</td><td className="px-3 py-2">{oferta.aulasPorSemana}</td><td className="px-3 py-2">{oferta.cargaHorariaSemanal}</td>
        </tr>)}</tbody>
      </table></div>}
  </div>;
}

/** Agenda semanal e relatório de carga horária de um professor, por ano letivo. */
export function ProfessorDetailPage() {
  const { id = '' } = useParams();
  const [params, setParams] = useSearchParams();
  const aba = params.get('aba') === 'relatorio' ? 'relatorio' : 'agenda';
  const [anoLetivo, setAnoLetivo] = useState(new Date().getFullYear());
  const [professor, setProfessor] = useState<Professor | null>(null);
  const [estado, setEstado] = useState<Estado>('loading');

  useEffect(() => {
    setEstado('loading');
    api.get<Professor>(`/professores/${id}`).then((dados) => { setProfessor(dados); setEstado('ready'); }).catch(() => setEstado('error'));
  }, [id]);

  return <section className="space-y-5">
    <Link className="text-sm font-semibold text-teal-700" to="/pessoas">← Voltar para professores e técnicos</Link>
    {estado === 'loading' ? <p role="status">Carregando professor...</p> : null}
    {estado === 'error' ? <p role="alert" className="rounded-lg bg-rose-50 p-4 text-rose-800">Não foi possível carregar o professor.</p> : null}
    {estado === 'ready' && professor ? <>
      <header className="flex flex-wrap items-end justify-between gap-3">
        <div><h1 className="text-2xl font-bold text-navy">{professor.nome}</h1><p className="text-slate-600">{professor.qualificacao}</p></div>
        <label className="text-sm font-medium text-slate-700">Ano letivo
          <input type="number" min={2000} max={2100} value={anoLetivo} onChange={(event) => { const ano = Number(event.target.value); if (ano >= 2000 && ano <= 2100) setAnoLetivo(ano); }}
            className="mt-1 block w-28 rounded-lg border border-slate-300 px-3 py-2" />
        </label>
      </header>
      <div className="flex gap-2" role="tablist">
        <Button role="tab" aria-selected={aba === 'agenda'} variant={aba === 'agenda' ? 'primary' : 'secondary'} onClick={() => setParams({})}>Agenda</Button>
        <Button role="tab" aria-selected={aba === 'relatorio'} variant={aba === 'relatorio' ? 'primary' : 'secondary'} onClick={() => setParams({ aba: 'relatorio' })}>Relatório</Button>
      </div>
      <Card>{aba === 'agenda' ? <Agenda professorId={id} anoLetivo={anoLetivo} /> : <Relatorio professorId={id} anoLetivo={anoLetivo} />}</Card>
    </> : null}
  </section>;
}
