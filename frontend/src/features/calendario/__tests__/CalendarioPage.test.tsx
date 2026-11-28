import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { MemoryRouter } from 'react-router-dom';
import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest';
import { FeedbackProvider } from '../../../components/feedback/FeedbackProvider';
import { clearSession, saveSession } from '../../../services/session';
import type { Perfil } from '../../../types/auth';
import { limitesDoMes } from '../calendarioApi';
import { CalendarioPage } from '../CalendarioPage';

const hoje = new Date();
const { inicio, fim } = limitesDoMes(hoje.getFullYear(), hoje.getMonth());
const dia = (n: number) => `${inicio.slice(0, 8)}${String(n).padStart(2, '0')}`;

const server = setupServer();
beforeAll(() => server.listen({ onUnhandledRequest: 'error' }));
afterEach(() => { server.resetHandlers(); clearSession(); });
afterAll(() => server.close());

function login(perfil: Perfil) {
  saveSession({ token: 'jwt', expiraEm: new Date(Date.now() + 3_600_000).toISOString(), usuario: { id: 1, nome: 'Usuário', email: 'u@escola.test', perfil, referenciaId: perfil === 'ADMIN' ? null : 7 } });
}

function renderPage() {
  render(<FeedbackProvider><MemoryRouter><CalendarioPage /></MemoryRouter></FeedbackProvider>);
}

function dadosDoMes(eventos: unknown[] = [], avaliacoes: unknown[] = []) {
  const pedidos: string[] = [];
  server.use(
    http.get('/api/calendario/eventos', ({ request }) => { pedidos.push(new URL(request.url).search); return HttpResponse.json(eventos); }),
    http.get('/api/avaliacoes', ({ request }) => {
      pedidos.push(new URL(request.url).search);
      return HttpResponse.json({ content: avaliacoes, page: { size: 200, number: 0, totalElements: avaliacoes.length, totalPages: 1 } });
    }),
    http.get('/api/turmas/3', () => HttpResponse.json({ id: 3, codigo: '9A', nome: '9º Ano A', anoLetivo: hoje.getFullYear(), turno: 'MANHA', capacidade: 30, professores: [], disciplinas: [] }))
  );
  return pedidos;
}

describe('CalendarioPage', () => {
  it('shows the events and the assessments of the month with the period of the month in the query', async () => {
    login('PROFESSOR');
    const pedidos = dadosDoMes(
      [{ id: 1, titulo: 'Conselho de classe', descricao: null, tipo: 'REUNIAO', dataInicio: dia(10), dataFim: dia(11), turmaId: null, turmaCodigo: null, turmaNome: null }],
      [{ id: 9, turmaId: 3, disciplinaId: 5, bimestre: 4, tipo: 'PROVA', descricao: 'Prova de frações', peso: 1, notaMaxima: 10, data: dia(12) }]
    );
    renderPage();

    const grade = await screen.findByRole('grid');
    expect(within(within(grade).getByRole('gridcell', { name: dia(10) })).getByText('Conselho de classe')).toBeInTheDocument();
    expect(within(within(grade).getByRole('gridcell', { name: dia(11) })).getByText('Conselho de classe')).toBeInTheDocument();
    expect(await within(within(grade).getByRole('gridcell', { name: dia(12) })).findByText('Prova de frações (9A)')).toBeInTheDocument();
    expect(pedidos).toContain(`?inicio=${inicio}&fim=${fim}`);
    expect(pedidos.some((p) => p.includes(`dataInicio=${inicio}`) && p.includes(`dataFim=${fim}`))).toBe(true);
    // Só a coordenação cria eventos
    expect(screen.queryByRole('button', { name: 'Novo evento' })).not.toBeInTheDocument();
  });

  it('goes to the next month asking the API for the new period', async () => {
    login('PROFESSOR');
    const pedidos = dadosDoMes();
    renderPage();
    await screen.findByRole('grid');

    fireEvent.click(screen.getByRole('button', { name: 'Próximo mês' }));

    const proximo = limitesDoMes(hoje.getFullYear(), hoje.getMonth() + 1);
    await waitFor(() => expect(pedidos).toContain(`?inicio=${proximo.inicio}&fim=${proximo.fim}`));
  });

  it('lets the coordination create a school-wide event', async () => {
    login('ADMIN');
    dadosDoMes();
    let corpo: unknown = null;
    server.use(http.post('/api/calendario/eventos', async ({ request }) => {
      corpo = await request.json();
      return HttpResponse.json({ id: 2 }, { status: 201 });
    }));
    renderPage();
    await screen.findByRole('grid');

    fireEvent.click(screen.getByRole('button', { name: 'Novo evento' }));
    const form = await screen.findByRole('form', { name: 'Novo evento' });
    fireEvent.change(within(form).getByLabelText('Título'), { target: { value: 'Feriado municipal' } });
    fireEvent.change(within(form).getByLabelText('Tipo'), { target: { value: 'FERIADO' } });
    fireEvent.click(within(form).getByRole('button', { name: 'Salvar evento' }));

    await waitFor(() => expect(corpo).toEqual({ titulo: 'Feriado municipal', descricao: null, tipo: 'FERIADO', dataInicio: inicio, dataFim: inicio, turmaId: null }));
  });

  it('refuses an end date before the start date in the form', async () => {
    login('ADMIN');
    dadosDoMes();
    renderPage();
    await screen.findByRole('grid');

    fireEvent.click(screen.getByRole('button', { name: 'Novo evento' }));
    const form = await screen.findByRole('form', { name: 'Novo evento' });
    fireEvent.change(within(form).getByLabelText('Título'), { target: { value: 'Semana cultural' } });
    fireEvent.change(within(form).getByLabelText('Início'), { target: { value: dia(20) } });
    fireEvent.change(within(form).getByLabelText('Fim'), { target: { value: dia(19) } });
    fireEvent.click(within(form).getByRole('button', { name: 'Salvar evento' }));

    expect(await within(form).findByRole('alert')).toHaveTextContent('A data de fim deve ser igual ou posterior à data de início.');
  });
});
