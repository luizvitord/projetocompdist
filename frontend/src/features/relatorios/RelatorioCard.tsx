import { ReactNode, useEffect, useState } from 'react';
import { useFeedback } from '../../components/feedback/FeedbackProvider';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { salvarArquivo } from '../../services/download';
import { api, isApiProblem, type Arquivo } from '../../services/http';

type QueryValue = string | number | null | undefined;

type Props<T> = {
  titulo: string;
  descricao: string;
  /** Caminho do relatório na API; a pré-visualização pede formato=json e os botões, csv e pdf. */
  caminho: string;
  query: Record<string, QueryValue>;
  /** Falso enquanto falta um filtro obrigatório (ex.: a turma). */
  pronto?: boolean;
  aviso?: string;
  filtros?: ReactNode;
  children: (dados: T) => ReactNode;
};

/**
 * Cartão de um relatório: filtros, pré-visualização em tabela (formato JSON) e exportação em CSV e
 * PDF com os mesmos filtros, pelo api.download.
 */
export function RelatorioCard<T>({ titulo, descricao, caminho, query, pronto = true, aviso, filtros, children }: Props<T>) {
  const [dados, setDados] = useState<T | null>(null);
  const [estado, setEstado] = useState<'idle' | 'loading' | 'ready' | 'error'>('idle');
  const [erro, setErro] = useState('');
  const [exportando, setExportando] = useState<'csv' | 'pdf' | null>(null);
  const { showError } = useFeedback();
  const chave = JSON.stringify(query);

  useEffect(() => {
    if (!pronto) { setEstado('idle'); setDados(null); return; }
    const controller = new AbortController();
    setEstado('loading');
    api.get<T>(caminho, { query: { ...(JSON.parse(chave) as Record<string, QueryValue>), formato: 'json' }, signal: controller.signal })
      .then((resposta) => { setDados(resposta); setEstado('ready'); })
      .catch((error: unknown) => {
        if (controller.signal.aborted) return;
        setErro(isApiProblem(error) ? error.detail : 'Não foi possível gerar o relatório.');
        setEstado('error');
      });
    return () => controller.abort();
  }, [caminho, chave, pronto]);

  async function exportar(formato: 'csv' | 'pdf') {
    setExportando(formato);
    try {
      const arquivo: Arquivo = await api.download(caminho, { query: { ...(JSON.parse(chave) as Record<string, QueryValue>), formato } });
      salvarArquivo(arquivo);
    } catch (error) {
      showError(isApiProblem(error) ? error.detail : 'Não foi possível exportar o relatório.');
    } finally {
      setExportando(null);
    }
  }

  return <Card className="space-y-4">
    <header className="flex flex-wrap items-start justify-between gap-3">
      <div><h2 className="font-bold text-navy">{titulo}</h2><p className="text-sm text-slate-600">{descricao}</p></div>
      <div className="flex gap-2" role="group" aria-label={`Exportar ${titulo}`}>
        <Button variant="secondary" disabled={!pronto || exportando !== null} onClick={() => void exportar('csv')}>{exportando === 'csv' ? 'Exportando...' : 'Exportar CSV'}</Button>
        <Button variant="secondary" disabled={!pronto || exportando !== null} onClick={() => void exportar('pdf')}>{exportando === 'pdf' ? 'Exportando...' : 'Exportar PDF'}</Button>
      </div>
    </header>
    {filtros ? <div className="grid gap-3 text-sm sm:grid-cols-2 lg:grid-cols-3">{filtros}</div> : null}
    {!pronto && aviso ? <p className="text-sm text-slate-600">{aviso}</p> : null}
    {estado === 'loading' ? <p role="status">Gerando relatório...</p> : null}
    {estado === 'error' ? <p role="alert" className="rounded-lg bg-rose-50 p-3 text-sm text-rose-800">{erro}</p> : null}
    {estado === 'ready' && dados ? <div className="overflow-x-auto">{children(dados)}</div> : null}
  </Card>;
}

/** Tabela simples da pré-visualização. */
export function TabelaRelatorio({ colunas, linhas, vazio = 'Nenhum registro.' }: { colunas: string[]; linhas: ReactNode[][]; vazio?: string }) {
  if (linhas.length === 0) return <p className="text-sm text-slate-600">{vazio}</p>;
  return <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
    <thead className="bg-slate-50 text-xs uppercase text-slate-500"><tr>{colunas.map((coluna) => <th key={coluna} scope="col" className="px-3 py-2">{coluna}</th>)}</tr></thead>
    <tbody className="divide-y divide-slate-100">{linhas.map((linha, i) => <tr key={i}>{linha.map((celula, j) => <td key={j} className="px-3 py-2">{celula}</td>)}</tr>)}</tbody>
  </table>;
}

/** Número com vírgula; traço quando não há valor. */
export const numero = (valor: number | null | undefined, casas = 2) =>
  valor === null || valor === undefined ? '—' : valor.toLocaleString('pt-BR', { minimumFractionDigits: casas, maximumFractionDigits: casas });
