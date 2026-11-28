/** Boletim e boletim detalhado de exemplo (aluno 42), usados nos testes da página do aluno e do portal. */
export const ano = new Date().getFullYear();
const semMedia = (bimestre: number) => ({ bimestre, media: null, mediaSemRecuperacao: null, recuperacao: null, avaliacoesPendentes: 0 });

export const boletim = {
  alunoId: 42, anoLetivo: ano, mediaAprovacao: 6, frequenciaMinima: 75, situacao: 'CURSANDO', matriculas: [],
  disciplinas: [
    { disciplinaId: 3, codigo: 'MAT', nome: 'Matemática', mediaAnual: 7.4, avaliacoesPendentes: 1, situacao: 'CURSANDO', frequencia: null,
      bimestres: [{ bimestre: 1, media: 7.4, mediaSemRecuperacao: 7.4, recuperacao: null, avaliacoesPendentes: 0 }, { ...semMedia(2), avaliacoesPendentes: 1 }, semMedia(3), semMedia(4)] },
    { disciplinaId: 4, codigo: 'HIS', nome: 'História', mediaAnual: null, avaliacoesPendentes: 0, situacao: 'CURSANDO', frequencia: null,
      bimestres: [semMedia(1), semMedia(2), semMedia(3), semMedia(4)] }
  ]
};

export const detalhado = {
  alunoId: 42, anoLetivo: ano, disciplinas: [{ disciplinaId: 3, codigo: 'MAT', nome: 'Matemática', bimestres: [
    { bimestre: 1, totalAvaliacoes: 2, lancadas: 2, pendentes: 0, avaliacoes: [
      { avaliacaoId: 10, turmaId: 1, turmaCodigo: '9A', descricao: 'Prova 1', tipo: 'PROVA', data: `${ano}-03-10`, peso: 1, notaMaxima: 10, notaId: 40, nota: 8.5, situacao: 'LANCADA' },
      { avaliacaoId: 11, turmaId: 1, turmaCodigo: '9A', descricao: 'Trabalho em grupo', tipo: 'TRABALHO', data: `${ano}-03-20`, peso: 2, notaMaxima: 5, notaId: 41, nota: 3.5, situacao: 'LANCADA' }] },
    { bimestre: 2, totalAvaliacoes: 1, lancadas: 0, pendentes: 1, avaliacoes: [
      { avaliacaoId: 12, turmaId: 1, turmaCodigo: '9A', descricao: 'Prova 2', tipo: 'PROVA', data: `${ano}-05-10`, peso: 1, notaMaxima: 10, notaId: null, nota: null, situacao: 'PENDENTE' }] }
  ] }]
};
