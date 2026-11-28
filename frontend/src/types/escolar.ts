import type { IsoDate, IsoInstant } from './api';

export type MatriculaStatus = 'ATIVA' | 'TRANCADA' | 'TRANSFERIDA' | 'CONCLUIDA' | 'CANCELADA' | string;
export type Matricula = { id: number; matriculaAluno: string; alunoNome: string; turmaId: number; anoLetivo: number; status: MatriculaStatus; dataMatricula: IsoDate; dataEncerramento?: IsoDate | null; motivo?: string | null; matriculaOrigemId?: number | null; createdAt?: IsoInstant; updatedAt?: IsoInstant };
export type Avaliacao = { id: number; turmaId: number; disciplinaId: number; bimestre: number; tipo: string; descricao: string; peso: number; notaMaxima: number; data: IsoDate; createdAt?: IsoInstant; updatedAt?: IsoInstant };
export type Nota = { id: number; avaliacaoId: number; matriculaId: number; valor: number; createdAt?: IsoInstant; updatedAt?: IsoInstant };
export type NotaHistorico = { id: number; notaId: number; valorAnterior: number; valorNovo: number; motivo: string; alteradoEm: IsoInstant };
export type StatusPresenca = 'PRESENTE' | 'FALTA' | 'ATRASO' | 'JUSTIFICADA' | string;
export type RegistroChamada = { matriculaId: number; status: StatusPresenca; observacao?: string | null };
export type Chamada = { id: number; turmaId: number; disciplinaId: number; data: IsoDate; professorId?: number | null; registros: RegistroChamada[]; createdAt?: IsoInstant; updatedAt?: IsoInstant };
export type SituacaoNota = 'LANCADA' | 'PENDENTE';
export type AlunoNota = { matriculaId: number; alunoId: number; matriculaAluno: string; alunoNome: string; statusMatricula: MatriculaStatus; notaId: number | null; nota: number | null; situacao: SituacaoNota };
/** GET /avaliacoes/{id}/notas/relatorio: média, maior e menor nula enquanto nenhuma nota foi lançada. */
export type NotasAvaliacao = { avaliacaoId: number; descricao: string; tipo: string; data: IsoDate; bimestre: number; peso: number; notaMaxima: number; turmaId: number; turmaCodigo: string; turmaNome: string; disciplinaId: number; disciplinaCodigo: string | null; disciplinaNome: string | null; totalAlunos: number; lancadas: number; pendentes: number; media: number | null; maiorNota: number | null; menorNota: number | null; alunos: AlunoNota[] };
export type BoletimBimestre = { bimestre: number; media: number | null; mediaSemRecuperacao: number | null; recuperacao: number | null; avaliacoesPendentes: number };
export type BoletimDisciplina = { disciplinaId: number; codigo: string | null; nome: string | null; bimestres: BoletimBimestre[]; mediaAnual: number | null; avaliacoesPendentes: number; situacao: string };
/** GET /alunos/{id}/boletim (só os campos usados no frontend). */
export type Boletim = { alunoId: number; anoLetivo: number; mediaAprovacao: number; situacao: string; disciplinas: BoletimDisciplina[] };
export type AvaliacaoDoAluno = { avaliacaoId: number; turmaId: number; turmaCodigo: string; descricao: string; tipo: string; data: IsoDate; peso: number; notaMaxima: number; notaId: number | null; nota: number | null; situacao: SituacaoNota };
/** GET /alunos/{id}/notas: as avaliações de cada disciplina e bimestre com a nota do aluno. */
export type BoletimDetalhado = { alunoId: number; anoLetivo: number; disciplinas: { disciplinaId: number; codigo: string; nome: string; bimestres: { bimestre: number; totalAvaliacoes: number; lancadas: number; pendentes: number; avaliacoes: AvaliacaoDoAluno[] }[] }[] };
