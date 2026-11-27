import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { afterAll, afterEach, beforeAll, describe, expect, it, vi } from 'vitest';
import { FeedbackProvider } from '../../../components/feedback/FeedbackProvider';
import { ProfessorDetailPage } from '../ProfessorDetailPage';

const ano = new Date().getFullYear();
const server = setupServer();
beforeAll(() => server.listen({ onUnhandledRequest: 'error' }));
afterEach(() => { server.resetHandlers(); vi.restoreAllMocks(); });
afterAll(() => server.close());

function renderAt(path: string) {
  const router = createMemoryRouter([{ path: '/professores/:id', element: <ProfessorDetailPage /> }], { initialEntries: [path] });
  render(<FeedbackProvider><RouterProvider router={router} /></FeedbackProvider>);
}

const relatorio = {
  professorId: 7, professorNome: 'João Prado', anoLetivo: ano, totalTurmas: 2, aulasPorSemana: 3, minutosPorSemana: 200, horasPorSemana: 3.33,
  cargaHorariaSemanal: '3h20', ofertas: [
    { turmaId: 3, turmaCodigo: '9A', turmaNome: '9º Ano A', disciplinaId: 5, disciplinaCodigo: 'MAT', disciplinaNome: 'Matemática', aulasPorSemana: 3, minutosPorSemana: 200, horasPorSemana: 3.33, cargaHorariaSemanal: '3h20' },
    { turmaId: 4, turmaCodigo: '9B', turmaNome: '9º Ano B', disciplinaId: 6, disciplinaCodigo: 'FIS', disciplinaNome: 'Física', aulasPorSemana: 0, minutosPorSemana: 0, horasPorSemana: 0, cargaHorariaSemanal: '0h00' }
  ]
};

describe('ProfessorDetailPage', () => {
  it("shows the professor's weekly agenda with the class of each lesson", async () => {
    let query = '';
    server.use(
      http.get('/api/professores/7', () => HttpResponse.json({ id: 7, nome: 'João Prado', qualificacao: 'Licenciatura em Matemática', email: 'joao@escola.test', telefone: '' })),
      http.get('/api/professores/7/horarios', ({ request }) => {
        query = new URL(request.url).search;
        return HttpResponse.json([{ id: 1, turmaId: 3, turmaCodigo: '9A', turmaNome: '9º Ano A', disciplinaId: 5, disciplinaCodigo: 'MAT', disciplinaNome: 'Matemática',
          professorId: 7, professorNome: 'João Prado', diaSemana: 'SEGUNDA', horaInicio: '07:00', horaFim: '07:50', sala: 'Sala 2' }]);
      })
    );
    renderAt('/professores/7');

    expect(await screen.findByRole('heading', { name: 'João Prado' })).toBeVisible();
    expect((await screen.findAllByText('9A · Sala 2')).length).toBeGreaterThan(0);
    expect(query).toBe(`?anoLetivo=${ano}`);
  });

  it('shows the weekly workload and downloads the CSV and the PDF with the token', async () => {
    const autorizacoes: (string | null)[] = [];
    server.use(
      http.get('/api/professores/7', () => HttpResponse.json({ id: 7, nome: 'João Prado', qualificacao: 'Licenciatura', email: 'joao@escola.test', telefone: '' })),
      http.get('/api/professores/7/relatorio', ({ request }) => {
        const formato = new URL(request.url).searchParams.get('formato');
        autorizacoes.push(request.headers.get('Authorization'));
        if (formato === 'json') return HttpResponse.json(relatorio);
        return new HttpResponse(formato === 'csv' ? '﻿Turma;Disciplina' : '%PDF-1.4', {
          headers: { 'Content-Type': formato === 'csv' ? 'text/csv;charset=UTF-8' : 'application/pdf', 'Content-Disposition': `attachment; filename="carga-horaria-professor-7-20261127.${formato}"` }
        });
      })
    );
    // O jsdom não implementa object URLs
    const criarUrl = vi.fn(() => 'blob:relatorio');
    URL.createObjectURL = criarUrl;
    URL.revokeObjectURL = vi.fn();
    const baixados: string[] = [];
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) { baixados.push(this.download); });
    renderAt('/professores/7?aba=relatorio');

    expect(await screen.findByText('3h20', { selector: 'dd' })).toBeVisible();
    expect(screen.getByRole('link', { name: '9A' })).toHaveAttribute('href', '/turmas/3?aba=grade');
    expect(screen.getByText('0h00')).toBeVisible();

    fireEvent.click(screen.getByRole('button', { name: 'Exportar CSV' }));
    await waitFor(() => expect(baixados).toEqual(['carga-horaria-professor-7-20261127.csv']));
    fireEvent.click(screen.getByRole('button', { name: 'Exportar PDF' }));
    await waitFor(() => expect(baixados).toContain('carga-horaria-professor-7-20261127.pdf'));
    expect(criarUrl).toHaveBeenCalledTimes(2);
  });
});
