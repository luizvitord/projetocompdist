import { useEffect, useState } from 'react';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import type { Horario } from '../../types/grade';
import { CalendarioMensal } from '../calendario/CalendarioMensal';
import { itensDeEventos, useCalendario } from '../calendario/useCalendario';
import { gradeApi } from '../grade/gradeApi';
import { GradeSemanal } from '../grade/GradeSemanal';

/**
 * Grade de horários e calendário da turma do aluno no portal. O gateway libera para ALUNO e
 * RESPONSAVEL só a leitura da grade e do calendário (sem dados pessoais); as avaliações não entram.
 */
export function GradeECalendarioDoAluno({ turmaId }: { turmaId: number }) {
  const [horarios, setHorarios] = useState<Horario[]>([]);
  const [estadoGrade, setEstadoGrade] = useState<'loading' | 'ready' | 'error'>('loading');
  const hoje = new Date();
  const [mesAtual, setMesAtual] = useState({ ano: hoje.getFullYear(), mes: hoje.getMonth() });
  const { eventos, estado } = useCalendario(mesAtual.ano, mesAtual.mes, turmaId, false);

  useEffect(() => {
    const controller = new AbortController();
    setEstadoGrade('loading');
    gradeApi.daTurma(turmaId, controller.signal)
      .then((lista) => { setHorarios(lista); setEstadoGrade('ready'); })
      .catch(() => { if (!controller.signal.aborted) setEstadoGrade('error'); });
    return () => controller.abort();
  }, [turmaId]);

  const mudarMes = (delta: number) => setMesAtual(({ ano, mes }) => {
    const data = new Date(ano, mes + delta, 1);
    return { ano: data.getFullYear(), mes: data.getMonth() };
  });
  const titulo = new Date(mesAtual.ano, mesAtual.mes, 1).toLocaleDateString('pt-BR', { month: 'long', year: 'numeric' });

  return <>
    <Card>
      <h2 className="font-bold text-navy">Grade de horários</h2>
      <div className="mt-3">
        {estadoGrade === 'loading' ? <p role="status">Carregando grade...</p> : null}
        {estadoGrade === 'error' ? <p role="alert" className="text-sm text-rose-800">Não foi possível carregar a grade de horários.</p> : null}
        {estadoGrade === 'ready' ? <GradeSemanal horarios={horarios} detalhe="professor" vazio="A grade de horários da turma ainda não foi publicada." /> : null}
      </div>
    </Card>
    <Card>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="font-bold text-navy">Calendário</h2>
        <div className="flex items-center gap-2">
          <Button type="button" variant="secondary" aria-label="Mês anterior" onClick={() => mudarMes(-1)}>‹</Button>
          <span className="min-w-36 text-center text-sm font-semibold capitalize text-navy" aria-live="polite">{titulo}</span>
          <Button type="button" variant="secondary" aria-label="Próximo mês" onClick={() => mudarMes(1)}>›</Button>
        </div>
      </div>
      <div className="mt-3">
        {estado === 'loading' ? <p role="status">Carregando calendário...</p> : null}
        {estado === 'error' ? <p role="alert" className="text-sm text-rose-800">Não foi possível carregar o calendário.</p> : null}
        {estado === 'ready' ? <CalendarioMensal ano={mesAtual.ano} mes={mesAtual.mes} itens={itensDeEventos(eventos)} /> : null}
      </div>
    </Card>
  </>;
}
