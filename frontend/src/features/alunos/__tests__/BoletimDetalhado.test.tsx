import { render, screen, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterAll, afterEach, beforeAll, describe, expect, it } from 'vitest';
import { AlunoDetailPage } from '../AlunoDetailPage';
import { ano, boletim, detalhado } from './boletimFixtures';

const server = setupServer();
beforeAll(() => server.listen({ onUnhandledRequest: 'error' }));
afterEach(() => server.resetHandlers());
afterAll(() => server.close());

describe('Boletim detalhado na página do aluno', () => {
  it('shows each assessment with its grade per subject and term, the term average and the yearly average', async () => {
    server.use(
      http.get('/api/alunos/42', () => HttpResponse.json({ id: 42, matricula: '2026000042', nome: 'Gabriel', email: '', telefone: '', dataNascimento: '2012-01-01', endereco: '' })),
      http.get('/api/alunos/42/boletim', () => HttpResponse.json(boletim)),
      http.get('/api/frequencias/alunos/42', () => HttpResponse.json({ geral: { percentual: 100, abaixoDoMinimo: false } })),
      http.get('/api/alunos/42/notas', ({ request }) => {
        expect(new URL(request.url).searchParams.get('anoLetivo')).toBe(String(ano));
        return HttpResponse.json(detalhado);
      })
    );
    render(<MemoryRouter initialEntries={['/alunos/42']}><Routes><Route path="/alunos/:id" element={<AlunoDetailPage />} /></Routes></MemoryRouter>);

    const secao = await screen.findByRole('region', { name: `Boletim detalhado ${ano}` });
    const matematica = await within(secao).findByRole('article', { name: 'Matemática' });
    expect(within(matematica).getByText(/Média anual/)).toHaveTextContent('Média anual: 7,40');
    expect(within(matematica).getByText('(Cursando)')).toBeVisible();
    expect(within(matematica).getByText('1º bimestre · média 7,40')).toBeVisible();
    expect(within(matematica).getByText('2º bimestre · média — · 1 pendente(s)')).toBeVisible();

    const trabalho = within(matematica).getByText('Trabalho em grupo').closest('tr') as HTMLElement;
    expect(trabalho).toHaveTextContent('Trabalho');
    expect(trabalho).toHaveTextContent('20/03/');
    expect(trabalho).toHaveTextContent('3,5 de 5');
    const prova2 = within(matematica).getByText('Prova 2').closest('tr') as HTMLElement;
    expect(within(prova2).getByText('pendente')).toBeVisible();

    // Disciplina do boletim ainda sem avaliações
    const historia = within(secao).getByRole('article', { name: 'História' });
    expect(within(historia).getByText('Nenhuma avaliação lançada ainda.')).toBeVisible();
  });
});
