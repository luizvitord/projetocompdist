import { useState } from 'react';
import { useFeedback } from '../../components/feedback/FeedbackProvider';
import { Button } from '../../components/ui/Button';
import { useBuscaNaUrl } from '../../components/ui/useBuscaNaUrl';
import { salvarArquivo } from '../../services/download';
import { api, isApiProblem } from '../../services/http';
import { getSession } from '../../services/session';

type Formato = 'csv' | 'pdf';

/**
 * Exporta a listagem de alunos com o filtro atual (a busca da URL, a mesma da tabela). Só para a
 * coordenação: o gateway também recusa os outros perfis.
 */
export function ExportarAlunos() {
  const { busca } = useBuscaNaUrl();
  const [exportando, setExportando] = useState<Formato | null>(null);
  const { showError } = useFeedback();
  if (getSession()?.usuario.perfil !== 'ADMIN') return null;

  async function exportar(formato: Formato) {
    setExportando(formato);
    try {
      salvarArquivo(await api.download('/alunos/exportar', { query: { formato, busca: busca.trim() || undefined } }));
    } catch (error) {
      showError(isApiProblem(error) ? error.detail : 'Não foi possível exportar os alunos.');
    } finally {
      setExportando(null);
    }
  }

  return <div className="flex flex-wrap items-center justify-end gap-2" aria-label="Exportar alunos">
    <span className="text-xs text-slate-500">{busca.trim() ? `Exporta só o resultado da busca "${busca.trim()}"` : 'Exporta todos os alunos'}</span>
    <Button variant="secondary" disabled={exportando !== null} onClick={() => void exportar('csv')}>{exportando === 'csv' ? 'Exportando...' : 'Exportar CSV'}</Button>
    <Button variant="secondary" disabled={exportando !== null} onClick={() => void exportar('pdf')}>{exportando === 'pdf' ? 'Exportando...' : 'Exportar PDF'}</Button>
  </div>;
}
