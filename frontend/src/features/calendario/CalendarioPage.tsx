import { FormEvent, useMemo, useState } from 'react';
import { useFeedback } from '../../components/feedback/FeedbackProvider';
import { TurmaCombobox } from '../../components/busca/TurmaCombobox';
import { useTurmasPorId } from '../../components/busca/useTurmasPorId';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { ConfirmDialog } from '../../components/ui/ConfirmDialog';
import { Dialog } from '../../components/ui/Dialog';
import { isApiProblem } from '../../services/http';
import { getSession } from '../../services/session';
import { tipoEventoLabels, type EventoCalendario, type EventoCalendarioRequest, type TipoEventoCalendario } from '../../types/grade';
import type { Turma } from '../../types/turma';
import { calendarioApi, isoLocal } from './calendarioApi';
import { CalendarioMensal } from './CalendarioMensal';
import { coresAvaliacao, coresEvento, itensDeAvaliacoes, itensDeEventos, tipoAvaliacaoLabels, useCalendario } from './useCalendario';

const campoClass = 'mt-1 w-full rounded-lg border border-slate-300 bg-white px-3 py-2';
const TIPOS = Object.keys(tipoEventoLabels) as TipoEventoCalendario[];

function mensagemDeErro(error: unknown, padrao: string): string {
  if (!isApiProblem(error)) return padrao;
  const campos = Object.values(error.fieldErrors ?? {});
  return campos.length ? `${error.detail}: ${campos.join('; ')}` : error.detail;
}

/** Formulário de evento (criação e edição); a turma vazia vale para a escola inteira. */
function EventoForm({ evento, dataInicial, onSalvo, onCancelar }: { evento: EventoCalendario | null; dataInicial: string; onSalvo: () => void; onCancelar: () => void }) {
  const [erro, setErro] = useState('');
  const [salvando, setSalvando] = useState(false);
  const [turma, setTurma] = useState<Turma | null>(null);
  const { showSuccess } = useFeedback();
  const turmaAtual = evento?.turmaId ?? null;

  async function salvar(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const dados: EventoCalendarioRequest = {
      titulo: String(form.get('titulo') ?? '').trim(),
      descricao: String(form.get('descricao') ?? '').trim() || null,
      tipo: String(form.get('tipo')) as TipoEventoCalendario,
      dataInicio: String(form.get('dataInicio')),
      dataFim: String(form.get('dataFim')),
      turmaId: form.get('escolaInteira') === 'on' ? null : turma?.id ?? turmaAtual
    };
    setErro('');
    if (dados.dataFim < dados.dataInicio) { setErro('A data de fim deve ser igual ou posterior à data de início.'); return; }
    setSalvando(true);
    try {
      if (evento) await calendarioApi.atualizar(evento.id, dados);
      else await calendarioApi.criar(dados);
      showSuccess(evento ? 'Evento atualizado.' : 'Evento incluído no calendário.');
      onSalvo();
    } catch (error) {
      setErro(mensagemDeErro(error, 'Não foi possível salvar o evento.'));
    } finally {
      setSalvando(false);
    }
  }

  async function excluir() {
    if (!evento) return;
    try {
      await calendarioApi.excluir(evento.id);
      showSuccess('Evento removido do calendário.');
      onSalvo();
    } catch (error) {
      setErro(mensagemDeErro(error, 'Não foi possível remover o evento.'));
    }
  }

  return <form className="grid gap-3 text-sm" onSubmit={salvar} aria-label={evento ? 'Editar evento' : 'Novo evento'}>
    <label className="block font-medium text-slate-700">Título<input required name="titulo" maxLength={150} className={campoClass} defaultValue={evento?.titulo ?? ''} /></label>
    <label className="block font-medium text-slate-700">Tipo
      <select name="tipo" className={campoClass} defaultValue={evento?.tipo ?? 'EVENTO'}>{TIPOS.map((tipo) => <option key={tipo} value={tipo}>{tipoEventoLabels[tipo]}</option>)}</select>
    </label>
    <div className="grid grid-cols-2 gap-3">
      <label className="block font-medium text-slate-700">Início<input required type="date" name="dataInicio" className={campoClass} defaultValue={evento?.dataInicio ?? dataInicial} /></label>
      <label className="block font-medium text-slate-700">Fim<input required type="date" name="dataFim" className={campoClass} defaultValue={evento?.dataFim ?? dataInicial} /></label>
    </div>
    <label className="block font-medium text-slate-700">Descrição<textarea name="descricao" maxLength={1000} rows={2} className={campoClass} defaultValue={evento?.descricao ?? ''} /></label>
    <label className="flex items-center gap-2 font-medium text-slate-700"><input type="checkbox" name="escolaInteira" defaultChecked={turmaAtual === null} /> Vale para a escola inteira</label>
    <div className="text-slate-700">
      <TurmaCombobox name="turmaEvento" label={evento?.turmaCodigo ? `Turma (atual: ${evento.turmaCodigo})` : 'Turma (se não for da escola inteira)'} onSelect={setTurma} />
    </div>
    {erro ? <p role="alert" className="rounded-lg bg-rose-50 p-3 text-rose-800">{erro}</p> : null}
    <div className="flex flex-wrap gap-2">
      <Button type="submit" disabled={salvando}>{salvando ? 'Salvando...' : 'Salvar evento'}</Button>
      <Button type="button" variant="secondary" onClick={onCancelar}>Cancelar</Button>
      {evento ? <ConfirmDialog title="Remover evento" description={`Remover "${evento.titulo}" do calendário?`} confirmLabel="Remover" trigger={<Button type="button" variant="danger">Remover</Button>} onConfirm={excluir} /> : null}
    </div>
  </form>;
}

/**
 * Calendário escolar: visão mensal com os eventos e as avaliações do período, filtro por turma e, para
 * a coordenação, inclusão, edição e remoção de eventos.
 */
export function CalendarioPage() {
  const hoje = new Date();
  const [mesAtual, setMesAtual] = useState({ ano: hoje.getFullYear(), mes: hoje.getMonth() });
  const [turma, setTurma] = useState<Turma | null>(null);
  const [dialogo, setDialogo] = useState<{ aberto: boolean; evento: EventoCalendario | null }>({ aberto: false, evento: null });
  const admin = getSession()?.usuario.perfil === 'ADMIN';
  const { eventos, avaliacoes, estado, recarregar } = useCalendario(mesAtual.ano, mesAtual.mes, turma?.id ?? null, true);
  const turmas = useTurmasPorId(avaliacoes.map((avaliacao) => avaliacao.turmaId));

  const itens = useMemo(() => [
    ...itensDeEventos(eventos, admin ? (evento) => setDialogo({ aberto: true, evento }) : undefined),
    ...itensDeAvaliacoes(avaliacoes, (id) => turmas[id]?.codigo)
  ].sort((a, b) => a.inicio.localeCompare(b.inicio)), [eventos, avaliacoes, turmas, admin]);

  const mudarMes = (delta: number) => setMesAtual(({ ano, mes }) => {
    const data = new Date(ano, mes + delta, 1);
    return { ano: data.getFullYear(), mes: data.getMonth() };
  });
  const titulo = new Date(mesAtual.ano, mesAtual.mes, 1).toLocaleDateString('pt-BR', { month: 'long', year: 'numeric' });
  const fechar = () => setDialogo({ aberto: false, evento: null });

  return <section className="space-y-5">
    <header className="flex flex-wrap items-center justify-between gap-3">
      <h1 className="text-2xl font-bold text-navy">Calendário</h1>
      {admin ? <Dialog title={dialogo.evento ? 'Editar evento' : 'Novo evento'} open={dialogo.aberto} onOpenChange={(aberto) => setDialogo((atual) => ({ aberto, evento: aberto ? atual.evento : null }))}
        trigger={<Button type="button" onClick={() => setDialogo({ aberto: true, evento: null })}>Novo evento</Button>}>
        <EventoForm key={dialogo.evento?.id ?? 'novo'} evento={dialogo.evento} dataInicial={isoLocal(new Date(mesAtual.ano, mesAtual.mes, 1))} onCancelar={fechar} onSalvo={() => { fechar(); recarregar(); }} />
      </Dialog> : null}
    </header>
    <Card>
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div className="flex items-center gap-2">
          <Button type="button" variant="secondary" aria-label="Mês anterior" onClick={() => mudarMes(-1)}>‹</Button>
          <h2 className="min-w-40 text-center text-lg font-semibold capitalize text-navy" aria-live="polite">{titulo}</h2>
          <Button type="button" variant="secondary" aria-label="Próximo mês" onClick={() => mudarMes(1)}>›</Button>
          <Button type="button" variant="ghost" onClick={() => setMesAtual({ ano: hoje.getFullYear(), mes: hoje.getMonth() })}>Hoje</Button>
        </div>
        <div className="w-full text-sm text-slate-700 sm:w-auto sm:min-w-96">
          <TurmaCombobox name="turmaFiltro" label="Filtrar por turma" onSelect={setTurma} />
        </div>
      </div>
      <ul className="mt-4 flex flex-wrap gap-2 text-xs" aria-label="Legenda">
        {TIPOS.map((tipo) => <li key={tipo} className={`rounded px-2 py-0.5 ${coresEvento[tipo]}`}>{tipoEventoLabels[tipo]}</li>)}
        {Object.keys(coresAvaliacao).map((tipo) => <li key={tipo} className={`rounded px-2 py-0.5 ${coresAvaliacao[tipo]}`}>{tipoAvaliacaoLabels[tipo]}</li>)}
      </ul>
      <div className="mt-4">
        {estado === 'loading' ? <p role="status">Carregando calendário...</p> : null}
        {estado === 'error' ? <div role="alert" className="rounded-lg bg-rose-50 p-3 text-rose-800">Não foi possível carregar o calendário. <Button variant="secondary" className="ml-2" onClick={recarregar}>Tentar novamente</Button></div> : null}
        {estado === 'ready' ? <CalendarioMensal ano={mesAtual.ano} mes={mesAtual.mes} itens={itens} /> : null}
      </div>
    </Card>
  </section>;
}
