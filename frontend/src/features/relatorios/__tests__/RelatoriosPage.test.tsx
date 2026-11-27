import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { MemoryRouter } from 'react-router-dom';
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { FeedbackProvider } from '../../../components/feedback/FeedbackProvider';
import { RelatoriosPage } from '../RelatoriosPage';

const ano = new Date().getFullYear();
const server = setupServer();
beforeAll(() => server.listen({ onUnhandledRequest: 'error' }));
afterEach(() => { server.resetHandlers(); vi.restoreAllMocks(); });
afterAll(() => server.close());

const turma = { id: 3, codigo: '9A', nome: '9º Ano A', anoLetivo: ano, turno: 'MANHA', capacidade: 30, professores: [],
  disciplinas: [{ disciplinaId: 5, codigo: 'MAT', nome: 'Matemática', professorId: 7, professorNome: 'João' }] };

const pedidos: string[] = [];
const baixados: string[] = [];
beforeEach(() => {
  pedidos.length = 0;
  baixados.length = 0;
  URL.createObjectURL = vi.fn(() => 'blob:relatorio');
  URL.revokeObjectURL = vi.fn();
  vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) { baixados.push(this.download); });
  const registrar = (request: Request) => { const url = new URL(request.url); pedidos.push(url.pathname + url.search); return url; };
  const arquivo = (nome: string, url: URL) => new HttpResponse('x', { headers: { 'Content-Disposition': `attachment; filename="${nome}.${url.searchParams.get('formato')}"` } });
  server.use(
    http.get('/api/relatorios/visao-geral', ({ request }) => {
      const url = registrar(request);
      if (url.searchParams.get('formato') !== 'json') return arquivo('visao-geral', url);
      return HttpResponse.json({ anoLetivo: ano, alunos: 120, turmas: 5, professores: null, disciplinas: null, matriculasAtivas: 110,
        frequenciaMedia: 91.5, mediaGeral: 7.25, dadosAdministrativosDisponiveis: false });
    }),
    http.get('/api/relatorios/ocupacao', ({ request }) => {
      registrar(request);
      return HttpResponse.json({ anoLetivo: ano, capacidadeTotal: 30, matriculadosTotal: 27,
        turmas: [{ turmaId: 3, codigo: '9A', nome: '9º Ano A', turno: 'MANHA', capacidade: 30, matriculados: 27, vagas: 3, percentualOcupacao: 90 }] });
    }),
    http.get('/api/relatorios/carga-horaria', ({ request }) => {
      registrar(request);
      return HttpResponse.json({ anoLetivo: ano, totalAulasPorSemana: 3, professores: [
        { professorId: 7, professorNome: 'João Prado', turmas: 2, disciplinas: 2, aulasPorSemana: 3, minutosPorSemana: 150, horasPorSemana: 2.5, cargaHorariaSemanal: '2h30' }] });
    }),
    http.get('/api/relatorios/desempenho', ({ request }) => {
      const url = registrar(request);
      if (url.searchParams.get('formato') !== 'json') return arquivo('desempenho-9A', url);
      return HttpResponse.json({ turmaId: 3, turmaCodigo: '9A', turmaNome: '9º Ano A', anoLetivo: ano, mediaAprovacao: 6, disciplinas: [
        { disciplinaId: 5, codigo: 'MAT', nome: 'Matemática', alunos: 4, comMedia: 3, mediaTurma: 6.17, maiorMedia: 9, menorMedia: 4.5, aprovados: 1, emRecuperacao: 1, reprovados: 1, semNotas: 1 }] });
    }),
    http.get('/api/turmas', () => HttpResponse.json({ content: [turma], page: { size: 10, number: 0, totalElements: 1, totalPages: 1 } }))
  );
});

function renderPage() {
  render(<FeedbackProvider><MemoryRouter><RelatoriosPage /></MemoryRouter></FeedbackProvider>);
}

const cartao = (titulo: string) => screen.getByRole('heading', { name: titulo }).closest('section') as HTMLElement;

describe('RelatoriosPage', () => {
  it('previews the reports that need no class and says when the administrative data is missing', async () => {
    renderPage();

    const visao = cartao('Visão geral da escola');
    expect(await within(visao).findByText('120')).toBeVisible();
    expect(within(visao).getByText('91,50%')).toBeVisible();
    expect(within(visao).getAllByText('indisponível')).toHaveLength(2);
    expect(await within(cartao('Ocupação das turmas')).findByText('90,0%')).toBeVisible();
    expect(await within(cartao('Carga horária dos professores')).findByText('2h30')).toBeVisible();
    expect(pedidos).toEqual(expect.arrayContaining([`/api/relatorios/visao-geral?anoLetivo=${ano}&formato=json`,
      `/api/relatorios/ocupacao?anoLetivo=${ano}&formato=json`]));
    // Sem turma escolhida, nada é pedido e a exportação fica desabilitada
    expect(pedidos.some((p) => p.startsWith('/api/relatorios/desempenho') || p.startsWith('/api/frequencias'))).toBe(false);
    expect(within(cartao('Desempenho por turma e disciplina')).getByRole('button', { name: 'Exportar CSV' })).toBeDisabled();
  });

  it('exports the general view as CSV with the chosen school year', async () => {
    renderPage();
    const visao = cartao('Visão geral da escola');
    await within(visao).findByText('120');

    fireEvent.change(within(visao).getByLabelText('Ano letivo'), { target: { value: String(ano - 1) } });
    await waitFor(() => expect(pedidos).toContain(`/api/relatorios/visao-geral?anoLetivo=${ano - 1}&formato=json`));
    fireEvent.click(within(visao).getByRole('button', { name: 'Exportar CSV' }));

    await waitFor(() => expect(baixados).toEqual(['visao-geral.csv']));
    expect(pedidos).toContain(`/api/relatorios/visao-geral?anoLetivo=${ano - 1}&formato=csv`);
  });

  it('generates the performance report after choosing the class and exports the PDF', async () => {
    renderPage();
    const desempenho = cartao('Desempenho por turma e disciplina');

    fireEvent.focus(within(desempenho).getByRole('combobox', { name: 'Turma' }));
    fireEvent.click(await within(desempenho).findByRole('option', { name: /9A/ }));

    expect(await within(desempenho).findByText('6,17')).toBeVisible();
    expect(pedidos).toContain('/api/relatorios/desempenho?turmaId=3&formato=json');
    fireEvent.change(within(desempenho).getByLabelText('Disciplina'), { target: { value: '5' } });
    await waitFor(() => expect(pedidos).toContain('/api/relatorios/desempenho?turmaId=3&disciplinaId=5&formato=json'));

    fireEvent.click(within(desempenho).getByRole('button', { name: 'Exportar PDF' }));
    await waitFor(() => expect(baixados).toEqual(['desempenho-9A.pdf']));
  });
});
