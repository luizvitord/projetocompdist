import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { MemoryRouter } from 'react-router-dom';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import { AvaliacoesPage } from '../AvaliacoesPage';
import { FeedbackProvider } from '../../../components/feedback/FeedbackProvider';

const server = setupServer();
beforeAll(() => server.listen({ onUnhandledRequest: 'error' }));
afterEach(() => server.resetHandlers());
afterAll(() => server.close());

const turma = { id: 1, codigo: '9A', nome: 'Turma A', anoLetivo: 2026, turno: 'MANHA', capacidade: 30, professores: [], disciplinas: [{ disciplinaId: 2, codigo: 'MAT', nome: 'Matemática', professorId: null, professorNome: null }] };
const matricula = (id: number, matriculaAluno: string, alunoNome: string, status = 'ATIVA') => ({ id, alunoId: id * 10, matriculaAluno, alunoNome, turmaId: 1, anoLetivo: 2026, status, dataMatricula: '2026-02-01' });

let lancamento: unknown;
let correcoes: { id: string; corpo: unknown }[];
beforeEach(() => {
  lancamento = undefined;
  correcoes = [];
  server.use(
    http.get('/api/avaliacoes', () => HttpResponse.json({ content: [{ id: 3, descricao: 'Prova 1', turmaId: 1, disciplinaId: 2, bimestre: 1, tipo: 'PROVA', peso: 1, notaMaxima: 10, data: '2026-03-10' }], page: { size: 20, number: 0, totalElements: 1, totalPages: 1 } })),
    http.get('/api/turmas', () => HttpResponse.json({ content: [turma], page: { size: 100, number: 0, totalElements: 1, totalPages: 1 } })),
    http.get('/api/turmas/1', () => HttpResponse.json(turma)),
    // Gabriel já tem nota; Bia está pendente; Caio foi transferido sem nota (fica de fora)
    http.get('/api/matriculas', ({ request }) => {
      expect(new URL(request.url).searchParams.get('turmaId')).toBe('1');
      return HttpResponse.json({ content: [matricula(5, '202600001', 'Gabriel'), matricula(6, '202600002', 'Bia'), matricula(7, '202600003', 'Caio', 'TRANSFERIDA')], page: { size: 100, number: 0, totalElements: 3, totalPages: 1 } });
    }),
    http.get('/api/avaliacoes/3/notas', () => HttpResponse.json([{ id: 40, avaliacaoId: 3, matriculaId: 5, valor: 7.5 }])),
    http.get('/api/notas/40/historico', () => HttpResponse.json([{ id: 1, notaId: 40, valorAnterior: 6, valorNovo: 7.5, motivo: 'Revisão da prova', alteradoEm: '2026-03-12T13:00:00Z' }])),
    http.post('/api/avaliacoes/3/notas', async ({ request }) => { lancamento = await request.json(); return HttpResponse.json([{ id: 41 }], { status: 201 }); }),
    http.put('/api/notas/:id', async ({ params, request }) => { correcoes.push({ id: String(params.id), corpo: await request.json() }); return HttpResponse.json({ id: Number(params.id) }); })
  );
});

async function abrirLancamento() {
  render(<FeedbackProvider><MemoryRouter><AvaliacoesPage /></MemoryRouter></FeedbackProvider>);
  expect(await screen.findByText('9A — Turma A')).toBeVisible();
  fireEvent.click(await screen.findByRole('button', { name: 'Lançar notas' }));
  return screen.findByRole('dialog', { name: 'Lançar notas' });
}

describe('grade entry', () => {
  it('shows the grades already posted, the maximum grade and the status of each student', async () => {
    const dialogo = await abrirLancamento();

    expect(await within(dialogo).findByLabelText('Nota de Gabriel')).toHaveValue(7.5);
    expect(within(dialogo).getByLabelText('Nota de Bia')).toHaveValue(null);
    expect(within(dialogo).queryByText(/Caio/)).not.toBeInTheDocument();
    expect(within(dialogo).getByText(/Nota máxima:/)).toHaveTextContent('Nota máxima: 10');
    expect(within(dialogo).getByText('1 de 2 lançada(s)', { exact: false })).toBeVisible();
    const gabriel = within(dialogo).getByText('Gabriel — 202600001').closest('li') as HTMLElement;
    const bia = within(dialogo).getByText('Bia — 202600002').closest('li') as HTMLElement;
    expect(within(gabriel).getByText('lançada')).toBeVisible();
    expect(within(bia).getByText('pendente')).toBeVisible();
    // Histórico só para quem já tem nota
    expect(within(bia).queryByRole('button', { name: /Histórico/ })).not.toBeInTheDocument();
  });

  it('posts new grades in a batch and corrects changed ones with PUT and the reason', async () => {
    const dialogo = await abrirLancamento();
    fireEvent.change(await within(dialogo).findByLabelText('Nota de Bia'), { target: { value: '8.5' } });
    fireEvent.change(within(dialogo).getByLabelText('Nota de Gabriel'), { target: { value: '9' } });
    fireEvent.change(within(dialogo).getByLabelText('Motivo da correção'), { target: { value: 'Erro de digitação' } });
    fireEvent.click(within(dialogo).getByRole('button', { name: 'Salvar notas' }));

    await waitFor(() => expect(correcoes).toEqual([{ id: '40', corpo: { valor: 9, motivo: 'Erro de digitação' } }]));
    expect(lancamento).toEqual([{ matriculaAluno: '202600002', valor: 8.5 }]);
    expect(await screen.findByText('Notas salvas: 1 lançada(s) e 1 corrigida(s).')).toBeVisible();
  });

  it('does not send unchanged grades and asks for the reason of a correction', async () => {
    const dialogo = await abrirLancamento();
    await within(dialogo).findByLabelText('Nota de Gabriel');
    fireEvent.click(within(dialogo).getByRole('button', { name: 'Salvar notas' }));
    expect(await screen.findByText('Nenhuma nota nova ou alterada para salvar.')).toBeVisible();

    fireEvent.change(within(dialogo).getByLabelText('Nota de Gabriel'), { target: { value: '6' } });
    fireEvent.click(within(dialogo).getByRole('button', { name: 'Salvar notas' }));
    expect(await screen.findByText('Informe o motivo da correção das notas alteradas.')).toBeVisible();
    expect(lancamento).toBeUndefined();
    expect(correcoes).toEqual([]);
  });

  it('opens the correction history of a posted grade', async () => {
    const dialogo = await abrirLancamento();
    fireEvent.click(await within(dialogo).findByRole('button', { name: 'Histórico da nota de Gabriel' }));

    const historico = await within(dialogo).findByRole('list', { name: 'Histórico de correções' });
    expect(historico).toHaveTextContent('6 → 7,5');
    expect(historico).toHaveTextContent('Revisão da prova');
  });
});

describe('evaluation list loading failures', () => {
  it('offers a retry instead of loading evaluations forever after an API failure', async () => {
    server.use(
      http.get('/api/avaliacoes', () => HttpResponse.json({ detail: 'Indisponível' }, { status: 500 })),
      http.get('/api/turmas', () => HttpResponse.json({ content: [], page: { size: 100, number: 0, totalElements: 0, totalPages: 0 } }))
    );
    render(<FeedbackProvider><MemoryRouter><AvaliacoesPage /></MemoryRouter></FeedbackProvider>);

    expect(await screen.findByRole('alert')).toHaveTextContent('Não foi possível carregar as avaliações.');
    expect(screen.getByRole('button', { name: 'Tentar novamente' })).toBeVisible();
    expect(screen.queryByText('Carregando avaliações...')).not.toBeInTheDocument();
  });
});
