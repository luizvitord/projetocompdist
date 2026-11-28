import type { Arquivo } from './http';

/**
 * Entrega ao navegador um arquivo baixado pela API: cria um object URL, clica num link temporário e
 * libera o URL logo depois.
 */
export function salvarArquivo({ blob, nomeArquivo }: Arquivo): void {
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = nomeArquivo;
  link.rel = 'noopener';
  document.body.appendChild(link);
  link.click();
  link.remove();
  // Alguns navegadores ainda leem o URL logo depois do clique
  setTimeout(() => URL.revokeObjectURL(url), 1_000);
}
