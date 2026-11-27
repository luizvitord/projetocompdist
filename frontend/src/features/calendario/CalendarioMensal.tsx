import { isoLocal } from './calendarioApi';

export type ItemCalendario = {
  chave: string;
  titulo: string;
  /** Rótulo do tipo (ex.: "Feriado", "Prova"). */
  tipo: string;
  /** Classes Tailwind de fundo e texto. */
  cor: string;
  inicio: string;
  fim: string;
  onSelecionar?: () => void;
};

const NOMES_DIAS = ['Dom', 'Seg', 'Ter', 'Qua', 'Qui', 'Sex', 'Sáb'];

/** Os dias das semanas que cobrem o mês, de domingo a sábado (5 ou 6 semanas). */
function diasDaGrade(ano: number, mes: number): Date[] {
  const primeiro = new Date(ano, mes, 1);
  const inicio = new Date(ano, mes, 1 - primeiro.getDay());
  const ultimo = new Date(ano, mes + 1, 0);
  const total = Math.ceil((primeiro.getDay() + ultimo.getDate()) / 7) * 7;
  return Array.from({ length: total }, (_, i) => new Date(inicio.getFullYear(), inicio.getMonth(), inicio.getDate() + i));
}

function itensDoDia(itens: ItemCalendario[], dia: string) {
  return itens.filter((item) => item.inicio <= dia && item.fim >= dia);
}

function Item({ item }: { item: ItemCalendario }) {
  const texto = <><span className="sr-only">{item.tipo}: </span>{item.titulo}</>;
  const classe = `block w-full truncate rounded px-1.5 py-0.5 text-left text-xs ${item.cor}`;
  return item.onSelecionar
    ? <button type="button" className={classe} title={`${item.tipo}: ${item.titulo}`} onClick={item.onSelecionar}>{texto}</button>
    : <span className={classe} title={`${item.tipo}: ${item.titulo}`}>{texto}</span>;
}

/**
 * Visão mensal em grade (sem biblioteca). No celular, a grade de sete colunas vira uma lista com os
 * dias que têm algum item.
 */
export function CalendarioMensal({ ano, mes, itens }: { ano: number; mes: number; itens: ItemCalendario[] }) {
  const hoje = isoLocal(new Date());
  const dias = diasDaGrade(ano, mes);
  const doMes = dias.filter((dia) => dia.getMonth() === mes);
  const nomeMes = new Date(ano, mes, 1).toLocaleDateString('pt-BR', { month: 'long', year: 'numeric' });
  return <>
    <div className="hidden md:block">
      <div className="grid grid-cols-7 gap-px overflow-hidden rounded-lg bg-slate-200 ring-1 ring-slate-200" role="grid" aria-label={`Calendário de ${nomeMes}`}>
        {NOMES_DIAS.map((nome) => <div key={nome} role="columnheader" className="bg-slate-50 px-2 py-1 text-xs font-semibold uppercase text-slate-500">{nome}</div>)}
        {dias.map((dia) => {
          const iso = isoLocal(dia);
          const foraDoMes = dia.getMonth() !== mes;
          return <div key={iso} role="gridcell" aria-label={iso} className={`min-h-24 space-y-1 p-1.5 ${foraDoMes ? 'bg-slate-50 text-slate-400' : 'bg-white'}`}>
            <span className={`inline-block rounded-full px-1.5 text-xs font-semibold ${iso === hoje ? 'bg-teal-700 text-white' : ''}`}>{dia.getDate()}</span>
            {foraDoMes ? null : itensDoDia(itens, iso).map((item) => <Item key={item.chave} item={item} />)}
          </div>;
        })}
      </div>
    </div>
    <ol className="space-y-3 md:hidden" aria-label={`Agenda de ${nomeMes}`}>
      {doMes.filter((dia) => itensDoDia(itens, isoLocal(dia)).length > 0).map((dia) => {
        const iso = isoLocal(dia);
        return <li key={iso}>
          <h3 className="text-xs font-semibold uppercase text-slate-500">{dia.toLocaleDateString('pt-BR', { weekday: 'short', day: '2-digit', month: '2-digit' })}</h3>
          <div className="mt-1 space-y-1">{itensDoDia(itens, iso).map((item) => <Item key={item.chave} item={item} />)}</div>
        </li>;
      })}
      {doMes.every((dia) => itensDoDia(itens, isoLocal(dia)).length === 0) ? <li className="text-sm text-slate-600">Nada marcado neste mês.</li> : null}
    </ol>
  </>;
}
