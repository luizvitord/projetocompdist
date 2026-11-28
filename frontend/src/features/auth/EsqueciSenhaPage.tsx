import { FormEvent, useState } from 'react';
import { Link } from 'react-router-dom';
import { Button } from '../../components/ui/Button';
import { isApiProblem } from '../../services/http';
import { solicitarRedefinicaoSenha } from './authApi';
import { AuthCard, inputClass } from './AuthCard';

/** Mesma mensagem exibida pela API: a tela nunca revela se o e-mail está cadastrado. */
export const MENSAGEM_PEDIDO_ENVIADO = 'Se o e-mail estiver cadastrado, você receberá um link para redefinir a senha.';

export function EsqueciSenhaPage() {
  const [enviado, setEnviado] = useState('');
  const [erro, setErro] = useState('');
  const [submitting, setSubmitting] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const email = String(new FormData(event.currentTarget).get('email') ?? '');
    setSubmitting(true);
    setErro('');
    try {
      await solicitarRedefinicaoSenha(email);
      setEnviado(MENSAGEM_PEDIDO_ENVIADO);
    } catch (error) {
      // 429 (limite por IP) e indisponibilidade não dizem nada sobre o e-mail; o resto vira a mensagem genérica
      setErro(isApiProblem(error) && (error.status === 429 || error.status === 503 || error.status === 0)
        ? error.detail
        : 'Não foi possível enviar o pedido agora. Tente novamente em instantes.');
    } finally {
      setSubmitting(false);
    }
  }

  return <AuthCard titulo="Esqueci minha senha" subtitulo="Informe o e-mail da sua conta. Enviaremos um link para você criar uma nova senha."
    rodape={<p className="mt-6 text-center text-sm"><Link to="/login" className="font-medium text-teal-700 hover:underline">Voltar para o login</Link></p>}>
    {enviado
      ? <p role="status" className="mt-6 rounded-lg bg-emerald-50 p-3 text-sm text-emerald-800">{enviado} Confira também a caixa de spam. O link vale por 30 minutos.</p>
      : <form className="mt-6 space-y-4" onSubmit={submit}>
        <label className="block text-sm font-medium text-slate-700">E-mail
          <input required name="email" type="email" autoComplete="email" maxLength={150} className={inputClass} placeholder="voce@exemplo.com" />
        </label>
        {erro ? <p role="alert" className="rounded-lg bg-rose-50 p-3 text-sm text-rose-800">{erro}</p> : null}
        <Button className="w-full" type="submit" disabled={submitting}>{submitting ? 'Enviando…' : 'Enviar link'}</Button>
      </form>}
  </AuthCard>;
}
