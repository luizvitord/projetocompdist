import type { IsoDate } from './api';

export type DiaSemana = 'SEGUNDA' | 'TERCA' | 'QUARTA' | 'QUINTA' | 'SEXTA' | 'SABADO';

export const DIAS_SEMANA: DiaSemana[] = ['SEGUNDA', 'TERCA', 'QUARTA', 'QUINTA', 'SEXTA', 'SABADO'];

export const diaSemanaLabels: Record<DiaSemana, string> = {
  SEGUNDA: 'Segunda', TERCA: 'Terça', QUARTA: 'Quarta', QUINTA: 'Quinta', SEXTA: 'Sexta', SABADO: 'Sábado'
};

/** Hora no formato HH:mm. */
export type Hora = string;

export type Horario = {
  id: number;
  turmaId: number;
  turmaCodigo: string;
  turmaNome: string;
  disciplinaId: number;
  disciplinaCodigo: string;
  disciplinaNome: string;
  professorId: number | null;
  professorNome: string | null;
  diaSemana: DiaSemana;
  horaInicio: Hora;
  horaFim: Hora;
  sala: string | null;
};

export type HorarioRequest = { disciplinaId: number; diaSemana: DiaSemana; horaInicio: Hora; horaFim: Hora; sala: string | null };

export type OfertaCarga = {
  turmaId: number; turmaCodigo: string; turmaNome: string; disciplinaId: number; disciplinaCodigo: string; disciplinaNome: string;
  aulasPorSemana: number; minutosPorSemana: number; horasPorSemana: number; cargaHorariaSemanal: string;
};

export type RelatorioProfessor = {
  professorId: number; professorNome: string; anoLetivo: number; totalTurmas: number; aulasPorSemana: number;
  minutosPorSemana: number; horasPorSemana: number; cargaHorariaSemanal: string; ofertas: OfertaCarga[];
};

export type TipoEventoCalendario = 'FERIADO' | 'RECESSO' | 'REUNIAO' | 'EVENTO' | 'INICIO_BIMESTRE' | 'FIM_BIMESTRE';

export const tipoEventoLabels: Record<TipoEventoCalendario, string> = {
  FERIADO: 'Feriado', RECESSO: 'Recesso', REUNIAO: 'Reunião', EVENTO: 'Evento', INICIO_BIMESTRE: 'Início de bimestre', FIM_BIMESTRE: 'Fim de bimestre'
};

export type EventoCalendario = {
  id: number; titulo: string; descricao: string | null; tipo: TipoEventoCalendario; dataInicio: IsoDate; dataFim: IsoDate;
  turmaId: number | null; turmaCodigo: string | null; turmaNome: string | null;
};

export type EventoCalendarioRequest = Omit<EventoCalendario, 'id' | 'turmaCodigo' | 'turmaNome'>;
