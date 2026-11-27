export type VisaoGeral = {
  anoLetivo: number; alunos: number; turmas: number; professores: number | null; disciplinas: number | null;
  matriculasAtivas: number; frequenciaMedia: number | null; mediaGeral: number | null; dadosAdministrativosDisponiveis: boolean;
};

export type FrequenciaTurma = {
  turmaId: number; disciplinaId: number | null; minimoPercentual: number;
  alunos: { alunoId: number; numeroMatricula: string; nome: string; totalAulas: number; presencas: number; faltas: number; atrasos: number; percentual: number | null; abaixoDoMinimo: boolean }[];
};

export type DesempenhoTurma = {
  turmaId: number; turmaCodigo: string; turmaNome: string; anoLetivo: number; mediaAprovacao: number;
  disciplinas: { disciplinaId: number; codigo: string | null; nome: string; alunos: number; comMedia: number; mediaTurma: number | null; maiorMedia: number | null; menorMedia: number | null; aprovados: number; emRecuperacao: number; reprovados: number; semNotas: number }[];
};

export type OcupacaoTurmas = {
  anoLetivo: number; capacidadeTotal: number; matriculadosTotal: number;
  turmas: { turmaId: number; codigo: string; nome: string; turno: string; capacidade: number | null; matriculados: number; vagas: number | null; percentualOcupacao: number | null }[];
};

export type CargaHorariaProfessores = {
  anoLetivo: number; totalAulasPorSemana: number;
  professores: { professorId: number; professorNome: string; turmas: number; disciplinas: number; aulasPorSemana: number; minutosPorSemana: number; horasPorSemana: number; cargaHorariaSemanal: string }[];
};
