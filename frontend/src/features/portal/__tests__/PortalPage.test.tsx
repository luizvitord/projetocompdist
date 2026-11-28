import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { routes } from '../../../app/routes';
import { FeedbackProvider } from '../../../components/feedback/FeedbackProvider';
import { clearSession, saveSession } from '../../../services/session';
import type { Perfil } from '../../../types/auth';
import { boletim, detalhado } from '../../alunos/__tests__/boletimFixtures';

vi.mock('../../notificacoes/notificacoesSocket', () => ({
  conectarNotificacoes: () => ({ desconectar: () => undefined })
}));

const atual = new Date().getFullYear();
const aluno = { id: 12, matricula: '2026000012', nome: 'Ana Souza', dataNascimento: '2012-03-04', endereco: 'Rua A, 1', telefone: '11999990000', email: 'ana@example.com' };
const matricula = (id: number, anoLetivo: number) => ({
  id, alunoId: 12, matriculaAluno: aluno.matricula, alunoNome: aluno.nome, turmaId: 3, anoLetivo, status: 'ATIVA', dataMatricula: `${anoLetivo}-02-01`
});

/** Every URL the page asked for, to prove it only reads the linked student. */
let pedidos: string[] = [];

const server = setupServer();
beforeAll(() => server.listen({ onUnhandledRequest: 'error' }));
afterAll(() => server.close());

beforeEach(() => {
  pedidos = [];
  server.events.on('request:start', ({ request }) => {
    const url = new URL(request.url);
    pedidos.push(url.pathname + url.search);
  });
  server.use(
    http.get('/api/notificacoes/nao-lidas/contagem', () => HttpResponse.json({ total: 0 })),
    http.get('/api/alunos/12', () => HttpResponse.json(aluno)),
    http.get('/api/matriculas', () => HttpResponse.json({
      content: [matricula(1, atual - 1), matricula(2, atual)],
      page: { size: 100, number: 0, totalElements: 2, totalPages: 1 }
    })),
    http.get('/api/alunos/12/boletim', ({ request }) => HttpResponse.json({
      ...boletim, alunoId: 12, situacao: 'EM_ANDAMENTO',
      disciplinas: [{ ...boletim.disciplinas[0], nome: `Matemática ${new URL(request.url).searchParams.get('anoLetivo')}`, mediaAnual: 8.5, situacao: 'APROVADO' }]
    })),
    http.get('/api/alunos/12/notas', () => HttpResponse.json({ ...detalhado, alunoId: 12 })),
    http.get('/api/frequencias/alunos/12', () => HttpResponse.json({ geral: { percentual: 92.5, abaixoDoMinimo: false } })),
    http.get('/api/turmas/3/horarios', () => HttpResponse.json([{
      id: 40, turmaId: 3, turmaCodigo: '9A', turmaNome: '9º Ano A', disciplinaId: 5, disciplinaCodigo: 'MAT', disciplinaNome: 'Matemática',
      professorId: 7, professorNome: 'João Prado', diaSemana: 'SEGUNDA', horaInicio: '07:00', horaFim: '07:50', sala: 'Sala 2'
    }])),
    http.get('/api/calendario/eventos', () => HttpResponse.json([{
      id: 1, titulo: 'Reunião de pais', descricao: null, tipo: 'REUNIAO', dataInicio: `${atual}-01-01`, dataFim: `${atual}-12-31`,
      turmaId: 3, turmaCodigo: '9A', turmaNome: '9º Ano A'
    }]))
  );
});

afterEach(() => {
  server.events.removeAllListeners();
  server.resetHandlers();
  clearSession();
});

function login(perfil: Perfil, referenciaId: number | null) {
  saveSession({
    token: 'jwt', expiraEm: new Date(Date.now() + 3_600_000).toISOString(),
    usuario: { id: 5, nome: 'Usuário do portal', email: 'portal@distrischool.com', perfil, referenciaId }
  });
}

function renderAt(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  render(<FeedbackProvider><RouterProvider router={router} /></FeedbackProvider>);
  return router;
}

const pedidosDeDados = () => pedidos.filter((pedido) => !pedido.startsWith('/api/notificacoes'));

describe('PortalPage', () => {
  it("shows the student's own data, boletim and frequencia to ALUNO", async () => {
    login('ALUNO', 12);
    renderAt('/portal');

    expect(await screen.findByRole('heading', { name: 'Meu portal' })).toBeVisible();
    expect(screen.getByText(`Ana Souza · Matrícula ${aluno.matricula}`)).toBeVisible();
    expect(await screen.findByRole('heading', { name: `Meu boletim (${atual})` })).toBeVisible();
    expect(await screen.findByText(`Matemática ${atual}: média 8.5 — APROVADO`)).toBeVisible();
    expect(screen.getByRole('heading', { name: `Minha frequência (${atual})` })).toBeVisible();
    expect(await screen.findByText('92.5% — Frequência adequada')).toBeVisible();
    // The coordination sidebar is not there; the notification bell is
    expect(screen.queryByRole('navigation', { name: 'Navegação principal' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: /^Notificações/ })).toBeVisible();

    expect(pedidosDeDados()).toEqual(expect.arrayContaining([
      '/api/alunos/12', '/api/matriculas?alunoId=12&size=100',
      `/api/alunos/12/boletim?anoLetivo=${atual}`, `/api/alunos/12/notas?anoLetivo=${atual}`, `/api/frequencias/alunos/12?anoLetivo=${atual}`]));
    // Além dos dados do aluno, só a grade e o calendário da turma dele (sem dados pessoais)
    expect(pedidosDeDados().every((pedido) => /^\/api\/(alunos\/12(\/boletim|\/notas)?\?|alunos\/12$|matriculas\?alunoId=12&|frequencias\/alunos\/12\?|turmas\/3\/horarios$|calendario\/eventos\?inicio=[\d-]+&fim=[\d-]+&turmaId=3$)/.test(pedido))).toBe(true);
  });

  it('shows the detailed report card of the linked student only', async () => {
    login('RESPONSAVEL', 12);
    renderAt('/portal');

    const secao = await screen.findByRole('region', { name: `Notas de Ana Souza por avaliação (${atual})` });
    const matematica = await within(secao).findByRole('article', { name: `Matemática ${atual}` });
    expect(within(matematica).getByText('1º bimestre · média 7,40')).toBeVisible();
    expect((within(matematica).getByText('Prova 1').closest('tr') as HTMLElement)).toHaveTextContent('8,5 de 10');
    expect(within(within(matematica).getByText('Prova 2').closest('tr') as HTMLElement).getByText('pendente')).toBeVisible();
    expect(pedidos.filter((pedido) => pedido.includes('/notas'))).toEqual([`/api/alunos/12/notas?anoLetivo=${atual}`]);
  });

  it("shows the class schedule and the calendar of the student's class", async () => {
    login('ALUNO', 12);
    renderAt('/portal');

    expect(await screen.findByRole('heading', { name: 'Grade de horários' })).toBeVisible();
    expect((await screen.findAllByLabelText('Matemática, Segunda 07:00–07:50')).length).toBeGreaterThan(0);
    expect(screen.getAllByText('João Prado · Sala 2').length).toBeGreaterThan(0);
    expect(screen.getByRole('heading', { name: 'Calendário' })).toBeVisible();
    expect((await screen.findAllByText('Reunião de pais (9A)')).length).toBeGreaterThan(0);
  });

  it('switches the school year using the enrollments of the student', async () => {
    login('ALUNO', 12);
    renderAt('/portal');

    const seletor = await screen.findByRole('combobox', { name: 'Ano letivo' });
    expect([...seletor.querySelectorAll('option')].map((opcao) => opcao.textContent)).toEqual([String(atual), String(atual - 1)]);

    fireEvent.change(seletor, { target: { value: String(atual - 1) } });

    expect(await screen.findByRole('heading', { name: `Meu boletim (${atual - 1})` })).toBeVisible();
    expect(await screen.findByText(`Matemática ${atual - 1}: média 8.5 — APROVADO`)).toBeVisible();
    await waitFor(() => expect(pedidos).toContain(`/api/frequencias/alunos/12?anoLetivo=${atual - 1}`));
  });

  it('names the student for RESPONSAVEL', async () => {
    login('RESPONSAVEL', 12);
    renderAt('/portal');

    expect(await screen.findByRole('heading', { name: 'Acompanhamento de Ana Souza' })).toBeVisible();
    expect(await screen.findByRole('heading', { name: `Boletim de Ana Souza (${atual})` })).toBeVisible();
    expect(screen.getByRole('heading', { name: `Frequência de Ana Souza (${atual})` })).toBeVisible();
  });

  it('sends ALUNO and RESPONSAVEL from a coordination URL to the portal', async () => {
    login('RESPONSAVEL', 12);
    const router = renderAt('/alunos/13');

    expect(await screen.findByRole('heading', { name: 'Acompanhamento de Ana Souza' })).toBeVisible();
    expect(router.state.location.pathname).toBe('/portal');
    expect(pedidos.some((pedido) => pedido.includes('/13'))).toBe(false);
  });

  it('only tells an account without referenciaId to contact the school', async () => {
    login('ALUNO', null);
    renderAt('/portal');

    expect(await screen.findByRole('alert')).toHaveTextContent('Procure a coordenação da escola');
    expect(screen.queryByRole('combobox', { name: 'Ano letivo' })).not.toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: /boletim/i })).not.toBeInTheDocument();
    expect(pedidosDeDados()).toEqual([]);
  });

  it('explains when the student has no enrollment yet', async () => {
    login('ALUNO', 12);
    server.use(http.get('/api/matriculas', () => HttpResponse.json({ content: [], page: { size: 100, number: 0, totalElements: 0, totalPages: 0 } })));
    renderAt('/portal');

    expect(await screen.findByText(/Nenhuma matrícula encontrada/)).toBeVisible();
    expect(screen.queryByRole('heading', { name: /boletim/i })).not.toBeInTheDocument();
  });
});
