import { DIAS_SEMANA, diaSemanaLabels, type DiaSemana, type Horario } from '../../types/grade';

type Props = {
  horarios: Horario[];
  /** O que aparece em cada aula além da disciplina: a turma (agenda do professor) ou o professor (grade da turma). */
  detalhe: 'turma' | 'professor';
  /** Com a função, cada aula vira um botão (edição pela coordenação). */
  onSelecionar?: (horario: Horario) => void;
  vazio?: string;
};

/** Dias exibidos: segunda a sexta sempre; sábado só se houver aula. */
function diasVisiveis(horarios: Horario[]): DiaSemana[] {
  return DIAS_SEMANA.filter((dia) => dia !== 'SABADO' || horarios.some((h) => h.diaSemana === 'SABADO'));
}

/** Faixas de horário (início–fim) que aparecem em algum dia, em ordem. */
function faixas(horarios: Horario[]): string[] {
  return [...new Set(horarios.map((h) => `${h.horaInicio}–${h.horaFim}`))].sort();
}

function Aula({ horario, detalhe, onSelecionar }: { horario: Horario; detalhe: Props['detalhe']; onSelecionar?: Props['onSelecionar'] }) {
  const complemento = detalhe === 'turma' ? horario.turmaCodigo : horario.professorNome ?? 'sem professor';
  const conteudo = <>
    <span className="block font-semibold text-navy">{horario.disciplinaNome}</span>
    <span className="block text-xs text-slate-600">{complemento}{horario.sala ? ` · ${horario.sala}` : ''}</span>
  </>;
  const rotulo = `${horario.disciplinaNome}, ${diaSemanaLabels[horario.diaSemana]} ${horario.horaInicio}–${horario.horaFim}`;
  return onSelecionar
    ? <button type="button" aria-label={`Editar ${rotulo}`} onClick={() => onSelecionar(horario)} className="w-full rounded-md bg-teal-50 p-2 text-left ring-1 ring-teal-200 hover:bg-teal-100">{conteudo}</button>
    : <div aria-label={rotulo} className="rounded-md bg-teal-50 p-2 ring-1 ring-teal-200">{conteudo}</div>;
}

/**
 * Grade semanal (dias × horários). Em telas pequenas vira uma lista por dia, porque uma tabela de
 * seis colunas não cabe no celular.
 */
export function GradeSemanal({ horarios, detalhe, onSelecionar, vazio = 'Nenhum horário cadastrado.' }: Props) {
  if (horarios.length === 0) return <p className="text-sm text-slate-600">{vazio}</p>;
  const dias = diasVisiveis(horarios);
  const linhas = faixas(horarios);
  return <>
    <div className="hidden overflow-x-auto md:block">
      <table className="min-w-full table-fixed border-separate border-spacing-1 text-sm" aria-label="Grade semanal">
        <thead><tr><th className="w-28 text-left text-xs font-semibold uppercase text-slate-500">Horário</th>{dias.map((dia) => <th key={dia} className="text-left text-xs font-semibold uppercase text-slate-500">{diaSemanaLabels[dia]}</th>)}</tr></thead>
        <tbody>{linhas.map((faixa) => <tr key={faixa}>
          <th scope="row" className="whitespace-nowrap text-left align-top text-xs font-medium text-slate-600">{faixa}</th>
          {dias.map((dia) => <td key={dia} className="align-top">
            {horarios.filter((h) => h.diaSemana === dia && `${h.horaInicio}–${h.horaFim}` === faixa)
              .map((h) => <Aula key={h.id} horario={h} detalhe={detalhe} onSelecionar={onSelecionar} />)}
          </td>)}
        </tr>)}</tbody>
      </table>
    </div>
    <ol className="space-y-3 md:hidden" aria-label="Grade por dia">
      {dias.filter((dia) => horarios.some((h) => h.diaSemana === dia)).map((dia) => <li key={dia}>
        <h3 className="text-xs font-semibold uppercase text-slate-500">{diaSemanaLabels[dia]}</h3>
        <ul className="mt-1 space-y-1">{horarios.filter((h) => h.diaSemana === dia).sort((a, b) => a.horaInicio.localeCompare(b.horaInicio)).map((h) => <li key={h.id} className="flex gap-3">
          <span className="w-24 shrink-0 pt-2 text-xs text-slate-600">{h.horaInicio}–{h.horaFim}</span>
          <div className="flex-1"><Aula horario={h} detalhe={detalhe} onSelecionar={onSelecionar} /></div>
        </li>)}</ul>
      </li>)}
    </ol>
  </>;
}
