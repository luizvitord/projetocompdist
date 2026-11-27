import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest';
import { FeedbackProvider } from '../../../components/feedback/FeedbackProvider';
import type { Horario } from '../../../types/grade';
import type { Turma } from '../../../types/turma';
import { GradeTurmaTab } from '../GradeTurmaTab';

const turma: Turma = {
  id: 3, codigo: '9A', nome: '9º Ano A', anoLetivo: 2026, turno: 'MANHA', capacidade: 30, professores: [],
  disciplinas: [
    { disciplinaId: 5, codigo: 'MAT', nome: 'Matemática', professorId: 7, professorNome: 'João Prado' },
    { disciplinaId: 6, codigo: 'HIS', nome: 'História', professorId: null, professorNome: null }
  ]
};

const aula = (id: number, dia: Horario['diaSemana'], inicio: string, fim: string, disciplina = 'Matemática'): Horario => ({
  id, turmaId: 3, turmaCodigo: '9A', turmaNome: '9º Ano A', disciplinaId: disciplina === 'Matemática' ? 5 : 6, disciplinaCodigo: disciplina.slice(0, 3).toUpperCase(),
  disciplinaNome: disciplina, professorId: disciplina === 'Matemática' ? 7 : null, professorNome: disciplina === 'Matemática' ? 'João Prado' : null,
  diaSemana: dia, horaInicio: inicio, horaFim: fim, sala: null
});

const server = setupServer();
beforeAll(() => server.listen({ onUnhandledRequest: 'error' }));
afterEach(() => server.resetHandlers());
afterAll(() => server.close());

function renderTab(podeEditar: boolean) {
  render(<FeedbackProvider><GradeTurmaTab turma={turma} podeEditar={podeEditar} /></FeedbackProvider>);
}

describe('GradeTurmaTab', () => {
  it('shows the weekly grid with one column per weekday and the professor of each class', async () => {
    server.use(http.get('/api/turmas/3/horarios', () => HttpResponse.json([
      aula(1, 'SEGUNDA', '07:00', '07:50'), aula(2, 'QUARTA', '07:00', '07:50', 'História'), aula(3, 'SEGUNDA', '07:50', '08:40')
    ])));
    renderTab(false);

    const grade = await screen.findByRole('table', { name: 'Grade semanal' });
    expect(within(grade).getAllByRole('columnheader').map((th) => th.textContent)).toEqual(['Horário', 'Segunda', 'Terça', 'Quarta', 'Quinta', 'Sexta']);
    expect(within(grade).getAllByRole('rowheader').map((th) => th.textContent)).toEqual(['07:00–07:50', '07:50–08:40']);
    expect(within(grade).getByText('sem professor')).toBeInTheDocument();
    // Sem permissão de edição: nem formulário, nem aula clicável
    expect(screen.queryByRole('form', { name: 'Incluir horário' })).not.toBeInTheDocument();
    expect(within(grade).queryAllByRole('button')).toHaveLength(0);
  });

  it('shows the conflict (409) inside the form and keeps what was typed', async () => {
    let corpo: unknown = null;
    server.use(
      http.get('/api/turmas/3/horarios', () => HttpResponse.json([])),
      http.post('/api/turmas/3/horarios', async ({ request }) => {
        corpo = await request.json();
        return HttpResponse.json({ status: 409, detail: 'O professor João Prado já tem aula de Física na turma 1B na segunda, 07:00–08:00' },
          { status: 409, headers: { 'Content-Type': 'application/problem+json' } });
      })
    );
    renderTab(true);

    const form = await screen.findByRole('form', { name: 'Incluir horário' });
    fireEvent.change(within(form).getByLabelText('Sala'), { target: { value: ' Lab 1 ' } });
    fireEvent.click(within(form).getByRole('button', { name: 'Incluir horário' }));

    expect(await within(form).findByRole('alert')).toHaveTextContent('O professor João Prado já tem aula de Física na turma 1B na segunda, 07:00–08:00');
    expect(corpo).toEqual({ disciplinaId: 5, diaSemana: 'SEGUNDA', horaInicio: '07:00', horaFim: '07:50', sala: 'Lab 1' });
    expect(within(form).getByLabelText('Sala')).toHaveValue(' Lab 1 ');
  });

  it('checks the interval before calling the API', async () => {
    server.use(http.get('/api/turmas/3/horarios', () => HttpResponse.json([])));
    renderTab(true);

    const form = await screen.findByRole('form', { name: 'Incluir horário' });
    fireEvent.change(within(form).getByLabelText('Fim'), { target: { value: '07:00' } });
    fireEvent.click(within(form).getByRole('button', { name: 'Incluir horário' }));

    expect(await within(form).findByRole('alert')).toHaveTextContent('A hora de fim deve ser depois da hora de início.');
  });

  it('edits a class chosen in the grid and reloads it', async () => {
    let lista = [aula(1, 'SEGUNDA', '07:00', '07:50')];
    let corpo: unknown = null;
    server.use(
      http.get('/api/turmas/3/horarios', () => HttpResponse.json(lista)),
      http.put('/api/turmas/3/horarios/1', async ({ request }) => {
        corpo = await request.json();
        lista = [aula(1, 'TERCA', '07:00', '07:50')];
        return HttpResponse.json(lista[0]);
      })
    );
    renderTab(true);

    fireEvent.click((await screen.findAllByRole('button', { name: 'Editar Matemática, Segunda 07:00–07:50' }))[0]);
    const form = await screen.findByRole('form', { name: 'Editar horário' });
    fireEvent.change(within(form).getByLabelText('Dia'), { target: { value: 'TERCA' } });
    fireEvent.click(within(form).getByRole('button', { name: 'Salvar alterações' }));

    await waitFor(() => expect(corpo).toMatchObject({ diaSemana: 'TERCA', disciplinaId: 5 }));
    expect((await screen.findAllByRole('button', { name: 'Editar Matemática, Terça 07:00–07:50' })).length).toBeGreaterThan(0);
    expect(await screen.findByRole('form', { name: 'Incluir horário' })).toBeInTheDocument();
  });
});
