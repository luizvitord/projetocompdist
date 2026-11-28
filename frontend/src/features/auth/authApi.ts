import { api } from '../../services/http';
import { clearSession, saveSession } from '../../services/session';
import type { Sessao } from '../../types/auth';

/** Faz login no usuarios-service (via gateway) e guarda o token para as próximas requisições. */
export async function signIn(email: string, senha: string): Promise<Sessao> {
  const session = await api.post<Sessao>('/auth/login', { email: email.trim(), senha });
  saveSession(session);
  return session;
}

/** Pede o link de redefinição; a resposta é a mesma exista o e-mail ou não. */
export async function solicitarRedefinicaoSenha(email: string): Promise<string> {
  const resposta = await api.post<{ mensagem: string }>('/auth/esqueci-senha', { email: email.trim() });
  return resposta.mensagem;
}

/** Troca a senha com o token do link recebido por e-mail (uso único). */
export async function redefinirSenha(token: string, senha: string): Promise<void> {
  await api.post<void>('/auth/redefinir-senha', { token, senha });
}

export function signOut(): void {
  clearSession();
}
