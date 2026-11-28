import { api } from '../../services/http';
import type { Horario, HorarioRequest, RelatorioProfessor } from '../../types/grade';

export const gradeApi = {
  daTurma: (turmaId: number | string, signal?: AbortSignal) => api.get<Horario[]>(`/turmas/${turmaId}/horarios`, { signal }),
  criar: (turmaId: number | string, horario: HorarioRequest) => api.post<Horario>(`/turmas/${turmaId}/horarios`, horario),
  atualizar: (turmaId: number | string, id: number, horario: HorarioRequest) => api.put<Horario>(`/turmas/${turmaId}/horarios/${id}`, horario),
  excluir: (turmaId: number | string, id: number) => api.delete<void>(`/turmas/${turmaId}/horarios/${id}`),
  doProfessor: (professorId: number | string, anoLetivo: number, signal?: AbortSignal) =>
    api.get<Horario[]>(`/professores/${professorId}/horarios`, { query: { anoLetivo }, signal }),
  relatorio: (professorId: number | string, anoLetivo: number, signal?: AbortSignal) =>
    api.get<RelatorioProfessor>(`/professores/${professorId}/relatorio`, { query: { anoLetivo, formato: 'json' }, signal }),
  exportarRelatorio: (professorId: number | string, anoLetivo: number, formato: 'csv' | 'pdf') =>
    api.download(`/professores/${professorId}/relatorio`, { query: { anoLetivo, formato } })
};
