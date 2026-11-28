import { FormEvent, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { Button } from '../../components/ui/Button';
import { isApiProblem } from '../../services/http';
import { redefinirSenha } from './authApi';
import { AuthCard, inputClass } from './AuthCard';

export const MENSAGEM_LINK_INVALIDO = 'Link inválido ou expirado';
export const MENSAGEM_SENHA_REDEFINIDA = 'Senha redefinida. Entre com a nova senha.';

/** Mesmas regras do cadastro de usuário no usuarios-service. */
const SENHA_MINIMA = 6;
const SENHA_MAXIMA = 72;

export function RedefinirSenhaPage() {
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const token = params.get('token') ?? '';
  const [linkInvalido, setLinkInvalido] = useState(token === '');
  const [erro, setErro] = useState('');
  const [submitting, setSubmitting] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const senha = String(form.get('senha') ?? '');
    const confirmacao = String(form.get('confirmacao') ?? '');
    setErro('');
    if (senha.length < SENHA_MINIMA || senha.length > SENHA_MAXIMA) {
      setErro(`A senha deve ter de ${SENHA_MINIMA} a ${SENHA_MAXIMA} caracteres.`);
      return;
    }
    if (senha !== confirmacao) {
      setErro('A confirmação não é igual à nova senha.');
      return;
    }
    setSubmitting(true);
    try {
      await redefinirSenha(token, senha);
      navigate('/login', { replace: true, state: { mensagem: MENSAGEM_SENHA_REDEFINIDA } });
    } catch (error) {
      setSubmitting(false);
      if (isApiProblem(error) && error.status === 400 && error.detail === MENSAGEM_LINK_INVALIDO) {
        setLinkInvalido(true);
        return;
      }
      setErro(isApiProblem(error) && error.detail ? error.detail : 'Não foi possível redefinir a senha agora. Tente novamente.');
    }
  }

  if (linkInvalido) {
    return <AuthCard titulo="Redefinir senha" subtitulo="Não foi possível usar este link.">
      <p role="alert" className="mt-6 rounded-lg bg-rose-50 p-3 text-sm text-rose-800">{MENSAGEM_LINK_INVALIDO}. Cada link vale por 30 minutos e só pode ser usado uma vez.</p>
      <p className="mt-6 flex flex-col gap-2 text-center text-sm sm:flex-row sm:justify-center sm:gap-4">
        <Link to="/esqueci-senha" className="font-medium text-teal-700 hover:underline">Pedir um novo link</Link>
        <Link to="/login" className="font-medium text-teal-700 hover:underline">Voltar para o login</Link>
      </p>
    </AuthCard>;
  }

  return <AuthCard titulo="Redefinir senha" subtitulo="Escolha uma nova senha para a sua conta."
    rodape={<p className="mt-6 text-center text-sm"><Link to="/login" className="font-medium text-teal-700 hover:underline">Voltar para o login</Link></p>}>
    <form className="mt-6 space-y-4" onSubmit={submit} noValidate>
      <label className="block text-sm font-medium text-slate-700">Nova senha
        <input required name="senha" type="password" autoComplete="new-password" minLength={SENHA_MINIMA} maxLength={SENHA_MAXIMA} className={inputClass} />
      </label>
      <label className="block text-sm font-medium text-slate-700">Confirmação da nova senha
        <input required name="confirmacao" type="password" autoComplete="new-password" maxLength={SENHA_MAXIMA} className={inputClass} />
      </label>
      <p className="text-xs text-slate-500">De {SENHA_MINIMA} a {SENHA_MAXIMA} caracteres. As sessões abertas com a senha antiga serão encerradas.</p>
      {erro ? <p role="alert" className="rounded-lg bg-rose-50 p-3 text-sm text-rose-800">{erro}</p> : null}
      <Button className="w-full" type="submit" disabled={submitting}>{submitting ? 'Salvando…' : 'Salvar nova senha'}</Button>
    </form>
  </AuthCard>;
}
