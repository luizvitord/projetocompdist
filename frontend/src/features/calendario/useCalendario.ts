import { useCallback, useEffect, useState } from 'react';
import type { Avaliacao } from '../../types/escolar';
import { tipoEventoLabels, type EventoCalendario, type TipoEventoCalendario } from '../../types/grade';
import { calendarioApi, limitesDoMes } from './calendarioApi';
import type { ItemCalendario } from './CalendarioMensal';

/** Uma cor por tipo de evento e por tipo de avaliação (a legenda da página usa as mesmas). */
export const coresEvento: Record<TipoEventoCalendario, string> = {
  FERIADO: 'bg-rose-100 text-rose-900',
  RECESSO: 'bg-orange-100 text-orange-900',
  REUNIAO: 'bg-sky-100 text-sky-900',
  EVENTO: 'bg-violet-100 text-violet-900',
  INICIO_BIMESTRE: 'bg-emerald-100 text-emerald-900',
  FIM_BIMESTRE: 'bg-lime-100 text-lime-900'
};

export const coresAvaliacao: Record<string, string> = {
  PROVA: 'bg-amber-200 text-amber-950',
  TRABALHO: 'bg-teal-100 text-teal-900',
  ATIVIDADE: 'bg-slate-200 text-slate-900',
  RECUPERACAO: 'bg-fuchsia-100 text-fuchsia-900'
};

export const tipoAvaliacaoLabels: Record<string, string> = { PROVA: 'Prova', TRABALHO: 'Trabalho', ATIVIDADE: 'Atividade', RECUPERACAO: 'Recuperação' };

/**
 * Eventos do calendário (e, para a coordenação e os professores, as avaliações) do mês, com o filtro
 * de turma. Com turma, vêm os eventos dela e os da escola inteira.
 */
export function useCalendario(ano: number, mes: number, turmaId: number | null, comAvaliacoes: boolean) {
  const [eventos, setEventos] = useState<EventoCalendario[]>([]);
  const [avaliacoes, setAvaliacoes] = useState<Avaliacao[]>([]);
  const [estado, setEstado] = useState<'loading' | 'ready' | 'error'>('loading');
  const [versao, setVersao] = useState(0);
  const recarregar = useCallback(() => setVersao((v) => v + 1), []);

  useEffect(() => {
    const controller = new AbortController();
    const { inicio, fim } = limitesDoMes(ano, mes);
    setEstado('loading');
    Promise.all([
      calendarioApi.eventos(inicio, fim, turmaId, controller.signal),
      comAvaliacoes ? calendarioApi.avaliacoes(inicio, fim, turmaId, controller.signal) : Promise.resolve([] as Avaliacao[])
    ]).then(([listaEventos, listaAvaliacoes]) => {
      setEventos(listaEventos);
      setAvaliacoes(listaAvaliacoes);
      setEstado('ready');
    }).catch(() => { if (!controller.signal.aborted) setEstado('error'); });
    return () => controller.abort();
  }, [ano, mes, turmaId, comAvaliacoes, versao]);

  return { eventos, avaliacoes, estado, recarregar };
}

export function itensDeEventos(eventos: EventoCalendario[], onSelecionar?: (evento: EventoCalendario) => void): ItemCalendario[] {
  return eventos.map((evento) => ({
    chave: `evento-${evento.id}`,
    titulo: evento.turmaCodigo ? `${evento.titulo} (${evento.turmaCodigo})` : evento.titulo,
    tipo: tipoEventoLabels[evento.tipo],
    cor: coresEvento[evento.tipo],
    inicio: evento.dataInicio,
    fim: evento.dataFim,
    onSelecionar: onSelecionar ? () => onSelecionar(evento) : undefined
  }));
}

export function itensDeAvaliacoes(avaliacoes: Avaliacao[], codigoTurma: (turmaId: number) => string | undefined): ItemCalendario[] {
  return avaliacoes.map((avaliacao) => {
    const turma = codigoTurma(avaliacao.turmaId);
    return {
      chave: `avaliacao-${avaliacao.id}`,
      titulo: turma ? `${avaliacao.descricao} (${turma})` : avaliacao.descricao,
      tipo: tipoAvaliacaoLabels[avaliacao.tipo] ?? avaliacao.tipo,
      cor: coresAvaliacao[avaliacao.tipo] ?? 'bg-slate-200 text-slate-900',
      inicio: avaliacao.data,
      fim: avaliacao.data
    };
  });
}
