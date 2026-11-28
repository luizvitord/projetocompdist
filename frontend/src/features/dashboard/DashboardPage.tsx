import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Card } from '../../components/ui/Card';
import { api } from '../../services/http';
import { getSession } from '../../services/session';
import type { VisaoGeral } from '../../types/relatorios';
import { IndicadoresVisaoGeral } from '../relatorios/RelatoriosPage';

const shortcuts = [
  ['Cadastrar aluno', '/alunos'], ['Organizar turmas', '/turmas'], ['Gerenciar matrículas', '/matriculas'], ['Registrar frequência', '/frequencia'], ['Lançar avaliações', '/avaliacoes']
];

/** Indicadores do ano para a coordenação (o relatório de visão geral é só ADMIN). */
function IndicadoresDoAno() {
  const [dados, setDados] = useState<VisaoGeral | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    api.get<VisaoGeral>('/relatorios/visao-geral', { signal: controller.signal }).then(setDados).catch(() => undefined);
    return () => controller.abort();
  }, []);
  if (!dados) return null;
  return <Card className="mt-6"><div className="mb-3 flex items-center justify-between"><h2 className="font-semibold text-slate-800">Indicadores de {dados.anoLetivo}</h2><Link className="text-sm font-semibold text-teal-700" to="/relatorios">Ver relatórios</Link></div><IndicadoresVisaoGeral dados={dados} /></Card>;
}

export function DashboardPage() {
  const admin = getSession()?.usuario.perfil === 'ADMIN';
  return <div className="max-w-5xl"><p className="text-sm font-semibold text-teal-700">Visão geral</p><h1 className="mt-1 text-3xl font-bold text-navy">Rotina da coordenação</h1><p className="mt-2 text-slate-600">Use os atalhos para iniciar os processos escolares.</p>{admin ? <IndicadoresDoAno /> : null}
    <div className="mt-8 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">{shortcuts.map(([label, to]) => <Link key={to} to={to}><Card className="h-full transition hover:-translate-y-0.5 hover:shadow-md"><h2 className="font-semibold text-slate-800">{label}</h2><p className="mt-2 text-sm text-slate-600">Abrir fluxo</p></Card></Link>)}</div>
  </div>;
}
