import { fireEvent, render, screen } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest';
import { LoginPage } from '../LoginPage';
import { MENSAGEM_LINK_INVALIDO, MENSAGEM_SENHA_REDEFINIDA, RedefinirSenhaPage } from '../RedefinirSenhaPage';

const server = setupServer();

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }));
afterEach(() => server.resetHandlers());
afterAll(() => server.close());

function renderPage(url: string) {
  const router = createMemoryRouter([
    { path: '/redefinir-senha', element: <RedefinirSenhaPage /> },
    { path: '/login', element: <LoginPage /> },
    { path: '/esqueci-senha', element: <h1>Pedir novo link</h1> }
  ], { initialEntries: [url] });
  render(<RouterProvider router={router} />);
}

function preencher(senha: string, confirmacao: string) {
  fireEvent.change(screen.getByLabelText('Nova senha'), { target: { value: senha } });
  fireEvent.change(screen.getByLabelText('Confirmação da nova senha'), { target: { value: confirmacao } });
  fireEvent.click(screen.getByRole('button', { name: 'Salvar nova senha' }));
}

describe('RedefinirSenhaPage', () => {
  it('sends the token from the link and goes back to the login with a success message', async () => {
    let corpo: unknown = null;
    server.use(http.post('/api/auth/redefinir-senha', async ({ request }) => {
      corpo = await request.json();
      return new HttpResponse(null, { status: 204 });
    }));
    renderPage('/redefinir-senha?token=Abc_123-xyz');

    preencher('nova-senha', 'nova-senha');

    expect(await screen.findByRole('status')).toHaveTextContent(MENSAGEM_SENHA_REDEFINIDA);
    expect(screen.getByRole('heading', { name: 'Acesso ao DistriSchool' })).toBeVisible();
    expect(corpo).toEqual({ token: 'Abc_123-xyz', senha: 'nova-senha' });
  });

  it('shows the invalid link message when the API refuses the token', async () => {
    server.use(http.post('/api/auth/redefinir-senha', () =>
      HttpResponse.json({ status: 400, detail: MENSAGEM_LINK_INVALIDO }, { status: 400 })));
    renderPage('/redefinir-senha?token=usado');

    preencher('nova-senha', 'nova-senha');

    expect(await screen.findByRole('alert')).toHaveTextContent(MENSAGEM_LINK_INVALIDO);
    expect(screen.queryByLabelText('Nova senha')).toBeNull();
    fireEvent.click(screen.getByRole('link', { name: 'Pedir um novo link' }));
    expect(await screen.findByRole('heading', { name: 'Pedir novo link' })).toBeVisible();
  });

  it('shows the invalid link message right away when the link has no token', () => {
    renderPage('/redefinir-senha');

    expect(screen.getByRole('alert')).toHaveTextContent(MENSAGEM_LINK_INVALIDO);
  });

  it('checks the password rules and the confirmation before calling the API', async () => {
    // Sem handler: qualquer chamada à API falharia o teste (onUnhandledRequest: 'error')
    renderPage('/redefinir-senha?token=abc');

    preencher('12345', '12345');
    expect(await screen.findByRole('alert')).toHaveTextContent('de 6 a 72 caracteres');

    preencher('nova-senha', 'outra-senha');
    expect(await screen.findByRole('alert')).toHaveTextContent('A confirmação não é igual');
  });
});
