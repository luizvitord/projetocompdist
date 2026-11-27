import { fireEvent, render, screen } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest';
import { LoginPage } from '../LoginPage';
import { clearSession, getSession } from '../../../services/session';

const server = setupServer();

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }));
afterEach(() => { server.resetHandlers(); clearSession(); });
afterAll(() => server.close());

function renderLogin(state?: unknown) {
  const router = createMemoryRouter([
    { path: '/login', element: <LoginPage /> },
    { path: '/dashboard', element: <h1>Painel da coordenação</h1> },
    { path: '/portal', element: <h1>Portal do aluno</h1> },
    { path: '/esqueci-senha', element: <h1>Esqueci minha senha</h1> }
  ], { initialEntries: [{ pathname: '/login', state }] });
  render(<RouterProvider router={router} />);
}

function fillAndSubmit(email: string, password: string) {
  fireEvent.change(screen.getByLabelText('E-mail'), { target: { value: email } });
  fireEvent.change(screen.getByLabelText('Senha'), { target: { value: password } });
  fireEvent.click(screen.getByRole('button', { name: 'Entrar' }));
}

describe('LoginPage', () => {
  it.each(['ALUNO', 'RESPONSAVEL'])('sends %s to the student portal after login', async (perfil) => {
    server.use(http.post('/api/auth/login', () => HttpResponse.json({
      token: 'jwt-token',
      expiraEm: new Date(Date.now() + 3_600_000).toISOString(),
      usuario: { id: 7, nome: 'Ana Souza', email: 'ana@example.com', perfil, referenciaId: 12 }
    })));
    renderLogin();

    fillAndSubmit('ana@example.com', 'segredo1');

    expect(await screen.findByRole('heading', { name: 'Portal do aluno' })).toBeVisible();
  });

  it('stores the session returned by the API and redirects', async () => {
    server.use(http.post('/api/auth/login', () => HttpResponse.json({
      token: 'jwt-token',
      expiraEm: new Date(Date.now() + 3_600_000).toISOString(),
      usuario: { id: 1, nome: 'Coordenação', email: 'coordenacao@distrischool.com', perfil: 'ADMIN', referenciaId: null }
    })));
    renderLogin();

    fillAndSubmit('coordenacao@distrischool.com', '123456');

    expect(await screen.findByRole('heading', { name: 'Painel da coordenação' })).toBeVisible();
    expect(getSession()?.token).toBe('jwt-token');
  });

  it('shows the API message and keeps the user on the page for invalid credentials', async () => {
    server.use(http.post('/api/auth/login', () =>
      HttpResponse.json({ status: 401, detail: 'Email ou senha inválidos' }, { status: 401 })));
    renderLogin();

    fillAndSubmit('coordenacao@distrischool.com', 'errada');

    expect(await screen.findByRole('alert')).toHaveTextContent('Email ou senha inválidos');
    expect(getSession()).toBeNull();
  });

  it('links to the password recovery page', async () => {
    renderLogin();

    fireEvent.click(screen.getByRole('link', { name: 'Esqueci minha senha' }));

    expect(await screen.findByRole('heading', { name: 'Esqueci minha senha' })).toBeVisible();
  });

  it('shows the success message after a password reset', () => {
    renderLogin({ mensagem: 'Senha redefinida. Entre com a nova senha.' });

    expect(screen.getByRole('status')).toHaveTextContent('Senha redefinida. Entre com a nova senha.');
  });

  it('tells how long to wait when the gateway limits login attempts', async () => {
    server.use(http.post('/api/auth/login', () => HttpResponse.json(
      { status: 429, detail: 'Muitas tentativas de login.' },
      { status: 429, headers: { 'Retry-After': '42' } })));
    renderLogin();

    fillAndSubmit('coordenacao@distrischool.com', '123456');

    expect(await screen.findByRole('alert')).toHaveTextContent('Aguarde 42 segundos');
  });
});
