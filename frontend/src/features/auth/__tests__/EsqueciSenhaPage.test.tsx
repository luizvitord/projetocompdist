import { fireEvent, render, screen } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest';
import { EsqueciSenhaPage, MENSAGEM_PEDIDO_ENVIADO } from '../EsqueciSenhaPage';

const server = setupServer();

beforeAll(() => server.listen({ onUnhandledRequest: 'error' }));
afterEach(() => server.resetHandlers());
afterAll(() => server.close());

function renderPage() {
  const router = createMemoryRouter([
    { path: '/esqueci-senha', element: <EsqueciSenhaPage /> },
    { path: '/login', element: <h1>Tela de login</h1> }
  ], { initialEntries: ['/esqueci-senha'] });
  render(<RouterProvider router={router} />);
}

function pedir(email: string) {
  fireEvent.change(screen.getByLabelText('E-mail'), { target: { value: email } });
  fireEvent.click(screen.getByRole('button', { name: 'Enviar link' }));
}

describe('EsqueciSenhaPage', () => {
  it.each(['ana@escola.test', 'ninguem@escola.test'])('shows the same success message for %s', async (email) => {
    let corpo: unknown = null;
    server.use(http.post('/api/auth/esqueci-senha', async ({ request }) => {
      corpo = await request.json();
      return HttpResponse.json({ mensagem: MENSAGEM_PEDIDO_ENVIADO }, { status: 202 });
    }));
    renderPage();

    pedir(`  ${email} `);

    expect(await screen.findByRole('status')).toHaveTextContent(MENSAGEM_PEDIDO_ENVIADO);
    expect(corpo).toEqual({ email });
    // O formulário some: não há como repetir o pedido sem recarregar
    expect(screen.queryByRole('button', { name: 'Enviar link' })).toBeNull();
  });

  it('tells how long to wait when the gateway limits the requests', async () => {
    server.use(http.post('/api/auth/esqueci-senha', () => HttpResponse.json(
      { status: 429, detail: 'Muitos pedidos.' }, { status: 429, headers: { 'Retry-After': '90' } })));
    renderPage();

    pedir('ana@escola.test');

    expect(await screen.findByRole('alert')).toHaveTextContent('90 segundos');
    expect(screen.queryByRole('status')).toBeNull();
  });

  it('goes back to the login page', async () => {
    renderPage();

    fireEvent.click(screen.getByRole('link', { name: 'Voltar para o login' }));

    expect(await screen.findByRole('heading', { name: 'Tela de login' })).toBeVisible();
  });
});
