import { FormEvent, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { Button } from '../../components/ui/Button';
import { isApiProblem } from '../../services/http';
import { signIn } from './authApi';
import { AuthCard, inputClass } from './AuthCard';
import { paginaInicial } from './perfis';

type LoginState = { from?: string; mensagem?: string } | null;

export function LoginPage() {
  const navigate = useNavigate();
  const location = useLocation();
  const state = location.state as LoginState;
  const [message, setMessage] = useState('');
  const [submitting, setSubmitting] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setSubmitting(true);
    setMessage('');
    try {
      const session = await signIn(String(form.get('email') ?? ''), String(form.get('password') ?? ''));
      // Uma rota que não é do perfil (ex.: /alunos para um ALUNO) é desviada pelas guardas de perfil
      const destination = state?.from ?? paginaInicial(session.usuario);
      navigate(destination, { replace: true });
    } catch (error) {
      // 401: senha errada; 429: limite de tentativas do gateway, com o tempo de espera
      setMessage(isApiProblem(error) && (error.status === 401 || error.status === 429)
        ? error.detail
        : 'Não foi possível entrar agora. Tente novamente em instantes.');
      setSubmitting(false);
    }
  }

  return <AuthCard titulo="Acesso ao DistriSchool" subtitulo="Entre com seu e-mail e senha."
    rodape={<p className="mt-6 rounded-lg bg-slate-50 p-3 text-xs text-slate-600">Primeiro acesso da coordenação: <strong>coordenacao@distrischool.com</strong> · <strong>123456</strong></p>}>
    {/* Depois de redefinir a senha, a tela de redefinição volta para cá com esta mensagem */}
    {state?.mensagem ? <p role="status" className="mt-4 rounded-lg bg-emerald-50 p-3 text-sm text-emerald-800">{state.mensagem}</p> : null}
    <form className="mt-6 space-y-4" onSubmit={submit}>
      <label className="block text-sm font-medium text-slate-700">E-mail
        <input required name="email" type="email" autoComplete="username" className={inputClass} placeholder="coordenacao@distrischool.com" />
      </label>
      <label className="block text-sm font-medium text-slate-700">Senha
        <input required name="password" type="password" autoComplete="current-password" className={inputClass} placeholder="••••••" />
      </label>
      {message ? <p role="alert" className="rounded-lg bg-rose-50 p-3 text-sm text-rose-800">{message}</p> : null}
      <Button className="w-full" type="submit" disabled={submitting}>{submitting ? 'Entrando…' : 'Entrar'}</Button>
    </form>
    <p className="mt-4 text-center text-sm">
      <Link to="/esqueci-senha" className="font-medium text-teal-700 hover:underline">Esqueci minha senha</Link>
    </p>
  </AuthCard>;
}
