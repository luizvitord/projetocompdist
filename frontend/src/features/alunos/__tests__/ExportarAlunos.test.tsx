import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { MemoryRouter } from 'react-router-dom';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { FeedbackProvider } from '../../../components/feedback/FeedbackProvider';
import { clearSession, saveSession } from '../../../services/session';
import type { Perfil } from '../../../types/auth';
import { ExportarAlunos } from '../ExportarAlunos';

const server = setupServer();
beforeAll(() => server.listen({ onUnhandledRequest: 'error' }));
afterEach(() => { server.resetHandlers(); clearSession(); vi.restoreAllMocks(); });
afterAll(() => server.close());

const baixados: string[] = [];
beforeEach(() => {
  baixados.length = 0;
  // O jsdom não implementa object URLs
  URL.createObjectURL = vi.fn(() => 'blob:alunos');
  URL.revokeObjectURL = vi.fn();
  vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) { baixados.push(this.download); });
});

function login(perfil: Perfil) {
  saveSession({ token: 'jwt', expiraEm: new Date(Date.now() + 3_600_000).toISOString(), usuario: { id: 1, nome: 'U', email: 'u@escola.test', perfil, referenciaId: perfil === 'ADMIN' ? null : 7 } });
}

function renderAt(url: string) {
  render(<FeedbackProvider><MemoryRouter initialEntries={[url]}><ExportarAlunos /></MemoryRouter></FeedbackProvider>);
}

describe('ExportarAlunos', () => {
  it('exports CSV and PDF with the current search and shows the loading state', async () => {
    login('ADMIN');
    const pedidos: string[] = [];
    let liberar: () => void = () => undefined;
    const pausa = new Promise<void>((resolve) => { liberar = resolve; });
    server.use(http.get('/api/alunos/exportar', async ({ request }) => {
      const url = new URL(request.url);
      pedidos.push(url.search);
      if (url.searchParams.get('formato') === 'csv') await pausa;
      const formato = url.searchParams.get('formato');
      return new HttpResponse('conteudo', { headers: { 'Content-Disposition': `attachment; filename="alunos-20261127.${formato}"` } });
    }));
    renderAt('/alunos?busca=ana');

    expect(screen.getByText('Exporta só o resultado da busca "ana"')).toBeVisible();
    fireEvent.click(screen.getByRole('button', { name: 'Exportar CSV' }));
    expect(await screen.findByRole('button', { name: 'Exportando...' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Exportar PDF' })).toBeDisabled();
    liberar();
    await waitFor(() => expect(baixados).toEqual(['alunos-20261127.csv']));

    fireEvent.click(await screen.findByRole('button', { name: 'Exportar PDF' }));
    await waitFor(() => expect(baixados).toContain('alunos-20261127.pdf'));
    expect(pedidos).toEqual(['?formato=csv&busca=ana', '?formato=pdf&busca=ana']);
  });

  it('shows the API error', async () => {
    login('ADMIN');
    server.use(http.get('/api/alunos/exportar', () => HttpResponse.json({ status: 400, detail: 'Dados inválidos' }, { status: 400 })));
    renderAt('/alunos');

    fireEvent.click(screen.getByRole('button', { name: 'Exportar PDF' }));

    expect(await screen.findByText('Dados inválidos')).toBeVisible();
    expect(baixados).toEqual([]);
  });

  it.each(['PROFESSOR', 'ALUNO'] as Perfil[])('is hidden for %s', (perfil) => {
    login(perfil);
    renderAt('/alunos');

    expect(screen.queryByRole('button', { name: /Exportar/ })).not.toBeInTheDocument();
  });
});
