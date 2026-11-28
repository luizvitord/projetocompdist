import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { MemoryRouter } from 'react-router-dom';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { AvaliacoesPage } from '../AvaliacoesPage';
import { FeedbackProvider } from '../../../components/feedback/FeedbackProvider';

const server = setupServer();
beforeAll(() => server.listen({ onUnhandledRequest: 'error' }));
afterEach(() => { server.resetHandlers(); vi.restoreAllMocks(); });
afterAll(() => server.close());

const turma = { id: 1, codigo: '9A', nome: 'Turma A', anoLetivo: 2026, turno: 'MANHA', capacidade: 30, professores: [], disciplinas: [{ disciplinaId: 2, codigo: 'MAT', nome: 'Matemática', professorId: null, professorNome: null }] };
const notas = {
  avaliacaoId: 3, descricao: 'Prova 1', tipo: 'PROVA', data: '2026-03-10', bimestre: 1, peso: 1, notaMaxima: 10, turmaId: 1, turmaCodigo: '9A', turmaNome: 'Turma A',
  disciplinaId: 2, disciplinaCodigo: 'MAT', disciplinaNome: 'Matemática', totalAlunos: 3, lancadas: 2, pendentes: 1, media: 6.75, maiorNota: 9, menorNota: 4.5,
  alunos: [
    { matriculaId: 5, alunoId: 50, matriculaAluno: '202600001', alunoNome: 'Ana', statusMatricula: 'ATIVA', notaId: 40, nota: 9, situacao: 'LANCADA' },
    { matriculaId: 6, alunoId: 60, matriculaAluno: '202600002', alunoNome: 'Bruno', statusMatricula: 'ATIVA', notaId: null, nota: null, situacao: 'PENDENTE' },
    { matriculaId: 7, alunoId: 70, matriculaAluno: '202600003', alunoNome: 'Caio', statusMatricula: 'TRANSFERIDA', notaId: 41, nota: 4.5, situacao: 'LANCADA' }
  ]
};

const pedidos: string[] = [];
const baixados: string[] = [];
beforeEach(() => {
  pedidos.length = 0;
  baixados.length = 0;
  URL.createObjectURL = vi.fn(() => 'blob:notas');
  URL.revokeObjectURL = vi.fn();
  vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) { baixados.push(this.download); });
  server.use(
    http.get('/api/avaliacoes', () => HttpResponse.json({ content: [{ id: 3, descricao: 'Prova 1', turmaId: 1, disciplinaId: 2, bimestre: 1, tipo: 'PROVA', peso: 1, notaMaxima: 10, data: '2026-03-10' }], page: { size: 20, number: 0, totalElements: 1, totalPages: 1 } })),
    http.get('/api/turmas', () => HttpResponse.json({ content: [turma], page: { size: 100, number: 0, totalElements: 1, totalPages: 1 } })),
    http.get('/api/turmas/1', () => HttpResponse.json(turma)),
    http.get('/api/avaliacoes/3/notas/relatorio', ({ request }) => {
      const url = new URL(request.url);
      pedidos.push(url.pathname + url.search);
      const formato = url.searchParams.get('formato');
      if (formato !== 'json') return new HttpResponse('x', { headers: { 'Content-Disposition': `attachment; filename="notas-avaliacao-3-20260310.${formato}"` } });
      return HttpResponse.json(notas);
    })
  );
});

async function abrirNotas() {
  render(<FeedbackProvider><MemoryRouter><AvaliacoesPage /></MemoryRouter></FeedbackProvider>);
  expect(await screen.findByText('9A — Turma A')).toBeVisible();
  fireEvent.click(await screen.findByRole('button', { name: 'Ver notas' }));
  return screen.findByRole('dialog', { name: 'Notas da avaliação' });
}

describe('Ver notas', () => {
  it('shows each student with the grade, the maximum grade, the status and the summary', async () => {
    const dialogo = await abrirNotas();

    const linhaAna = (await within(dialogo).findByText('Ana')).closest('tr') as HTMLElement;
    expect(within(linhaAna).getByText('202600001')).toBeVisible();
    expect(within(linhaAna).getByText('9')).toBeVisible();
    expect(within(linhaAna).getByText('10')).toBeVisible();
    expect(within(linhaAna).getByText('lançada')).toBeVisible();
    const linhaBruno = within(dialogo).getByText('Bruno').closest('tr') as HTMLElement;
    expect(within(linhaBruno).getByText('—')).toBeVisible();
    expect(within(linhaBruno).getByText('pendente')).toBeVisible();
    expect(within(dialogo).getByText('(matrícula transferida)')).toBeVisible();

    const resumo = within(dialogo).getByLabelText('Resumo das notas');
    expect(resumo).toHaveTextContent('Média6,75');
    expect(resumo).toHaveTextContent('Maior nota9');
    expect(resumo).toHaveTextContent('Menor nota4,5');
    expect(resumo).toHaveTextContent('Lançadas2 de 3');
    // Só leitura: nada de campos de nota
    expect(within(dialogo).queryByRole('spinbutton')).not.toBeInTheDocument();
    expect(pedidos).toEqual(['/api/avaliacoes/3/notas/relatorio?formato=json']);
  });

  it('exports the grades as CSV and PDF with api.download', async () => {
    const dialogo = await abrirNotas();
    await within(dialogo).findByText('Ana');

    fireEvent.click(within(dialogo).getByRole('button', { name: 'Exportar CSV' }));
    await waitFor(() => expect(baixados).toEqual(['notas-avaliacao-3-20260310.csv']));
    fireEvent.click(within(dialogo).getByRole('button', { name: 'Exportar PDF' }));
    await waitFor(() => expect(baixados).toEqual(['notas-avaliacao-3-20260310.csv', 'notas-avaliacao-3-20260310.pdf']));
    expect(pedidos).toContain('/api/avaliacoes/3/notas/relatorio?formato=pdf');
  });
});
