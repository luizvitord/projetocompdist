import { api } from '../../services/http';
import type { SpringPagedModel } from '../../services/pagination';
import type { Avaliacao } from '../../types/escolar';
import type { EventoCalendario, EventoCalendarioRequest } from '../../types/grade';

/** Avaliações de um mês cabem numa página; o calendário não pagina. */
export const LIMITE_AVALIACOES = 200;

export const calendarioApi = {
  eventos: (inicio: string, fim: string, turmaId: number | null, signal?: AbortSignal) =>
    api.get<EventoCalendario[]>('/calendario/eventos', { query: { inicio, fim, turmaId }, signal }),
  criar: (evento: EventoCalendarioRequest) => api.post<EventoCalendario>('/calendario/eventos', evento),
  atualizar: (id: number, evento: EventoCalendarioRequest) => api.put<EventoCalendario>(`/calendario/eventos/${id}`, evento),
  excluir: (id: number) => api.delete<void>(`/calendario/eventos/${id}`),
  avaliacoes: (inicio: string, fim: string, turmaId: number | null, signal?: AbortSignal) =>
    api.get<SpringPagedModel<Avaliacao>>('/avaliacoes', {
      query: { dataInicio: inicio, dataFim: fim, turmaId, page: 0, size: LIMITE_AVALIACOES, sort: ['data,asc', 'id,asc'] }, signal
    }).then((pagina) => pagina.content ?? [])
};

/** AAAA-MM-DD da data local (sem passar por UTC, que mudaria o dia perto da meia-noite). */
export function isoLocal(data: Date): string {
  const mes = String(data.getMonth() + 1).padStart(2, '0');
  const dia = String(data.getDate()).padStart(2, '0');
  return `${data.getFullYear()}-${mes}-${dia}`;
}

/** Primeiro e último dia do mês. */
export function limitesDoMes(ano: number, mes: number): { inicio: string; fim: string } {
  return { inicio: isoLocal(new Date(ano, mes, 1)), fim: isoLocal(new Date(ano, mes + 1, 0)) };
}
