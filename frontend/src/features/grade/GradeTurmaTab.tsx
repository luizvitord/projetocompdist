import { FormEvent, useCallback, useEffect, useState } from 'react';
import { useFeedback } from '../../components/feedback/FeedbackProvider';
import { Button } from '../../components/ui/Button';
import { Card } from '../../components/ui/Card';
import { ConfirmDialog } from '../../components/ui/ConfirmDialog';
import { isApiProblem } from '../../services/http';
import { DIAS_SEMANA, diaSemanaLabels, type DiaSemana, type Horario, type HorarioRequest } from '../../types/grade';
import type { Turma } from '../../types/turma';
import { gradeApi } from './gradeApi';
import { GradeSemanal } from './GradeSemanal';

const campoClass = 'mt-1 w-full rounded-lg border border-slate-300 bg-white px-3 py-2';

/** Mensagem do erro da API: o detalhe (ex.: o conflito do 409) e, na validação, os campos. */
function mensagemDeErro(error: unknown): string {
  if (!isApiProblem(error)) return 'Não foi possível salvar o horário.';
  const campos = Object.values(error.fieldErrors ?? {});
  return campos.length ? `${error.detail}: ${campos.join('; ')}` : error.detail;
}

/**
 * Aba "Grade de horários" do detalhe da turma: a grade semanal e, para a coordenação, o formulário
 * de inclusão e edição. O conflito (409) aparece no próprio formulário, com quem conflita.
 */
export function GradeTurmaTab({ turma, podeEditar }: { turma: Turma; podeEditar: boolean }) {
  const [horarios, setHorarios] = useState<Horario[]>([]);
  const [estado, setEstado] = useState<'loading' | 'ready' | 'error'>('loading');
  const [editando, setEditando] = useState<Horario | null>(null);
  const [erro, setErro] = useState('');
  const [salvando, setSalvando] = useState(false);
  const [formKey, setFormKey] = useState(0);
  const { showSuccess } = useFeedback();

  const carregar = useCallback((signal?: AbortSignal) => {
    setEstado('loading');
    return gradeApi.daTurma(turma.id, signal)
      .then((lista) => { setHorarios(lista); setEstado('ready'); })
      .catch((error: unknown) => { if (!signal?.aborted) setEstado(error instanceof DOMException ? 'ready' : 'error'); });
  }, [turma.id]);

  useEffect(() => {
    const controller = new AbortController();
    void carregar(controller.signal);
    return () => controller.abort();
  }, [carregar]);

  function limpar() { setEditando(null); setErro(''); setFormKey((valor) => valor + 1); }

  async function salvar(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (salvando) return;
    const form = new FormData(event.currentTarget);
    const sala = String(form.get('sala') ?? '').trim();
    const horario: HorarioRequest = {
      disciplinaId: Number(form.get('disciplinaId')),
      diaSemana: String(form.get('diaSemana')) as DiaSemana,
      horaInicio: String(form.get('horaInicio')),
      horaFim: String(form.get('horaFim')),
      sala: sala || null
    };
    setErro('');
    if (horario.horaFim <= horario.horaInicio) { setErro('A hora de fim deve ser depois da hora de início.'); return; }
    setSalvando(true);
    try {
      if (editando) await gradeApi.atualizar(turma.id, editando.id, horario);
      else await gradeApi.criar(turma.id, horario);
      showSuccess(editando ? 'Horário atualizado.' : 'Horário incluído na grade.');
      limpar();
      void carregar();
    } catch (error) {
      setErro(mensagemDeErro(error));
    } finally {
      setSalvando(false);
    }
  }

  async function excluir(horario: Horario) {
    try {
      await gradeApi.excluir(turma.id, horario.id);
      showSuccess('Horário removido da grade.');
      limpar();
      void carregar();
    } catch (error) {
      setErro(isApiProblem(error) ? error.detail : 'Não foi possível remover o horário.');
    }
  }

  return <div className="grid gap-5 xl:grid-cols-[1fr_22rem]">
    <Card>
      <h2 className="font-bold text-navy">Grade de horários</h2>
      <div className="mt-3">
        {estado === 'loading' ? <p role="status">Carregando grade...</p> : null}
        {estado === 'error' ? <div role="alert" className="rounded-lg bg-rose-50 p-3 text-sm text-rose-800">Não foi possível carregar a grade. <Button variant="secondary" className="ml-2" onClick={() => void carregar()}>Tentar novamente</Button></div> : null}
        {estado === 'ready' ? <GradeSemanal horarios={horarios} detalhe="professor" onSelecionar={podeEditar ? (h) => { setEditando(h); setErro(''); setFormKey((v) => v + 1); } : undefined}
          vazio={turma.disciplinas.length ? 'Nenhum horário cadastrado para esta turma.' : 'Oferte uma disciplina para montar a grade.'} /> : null}
      </div>
    </Card>
    {podeEditar ? <Card>
      <h2 className="font-bold text-navy">{editando ? 'Editar horário' : 'Incluir horário'}</h2>
      {turma.disciplinas.length === 0
        ? <p className="mt-3 text-sm text-slate-600">A turma ainda não tem disciplinas ofertadas.</p>
        : <form key={formKey} className="mt-3 grid gap-3 text-sm" onSubmit={salvar} aria-label={editando ? 'Editar horário' : 'Incluir horário'}>
          <label className="block font-medium text-slate-700">Disciplina
            <select required name="disciplinaId" className={campoClass} defaultValue={editando?.disciplinaId ?? turma.disciplinas[0]?.disciplinaId}>
              {turma.disciplinas.map((oferta) => <option key={oferta.disciplinaId} value={oferta.disciplinaId}>{oferta.codigo} — {oferta.nome}{oferta.professorNome ? ` (${oferta.professorNome})` : ''}</option>)}
            </select>
          </label>
          <label className="block font-medium text-slate-700">Dia
            <select required name="diaSemana" className={campoClass} defaultValue={editando?.diaSemana ?? 'SEGUNDA'}>
              {DIAS_SEMANA.map((dia) => <option key={dia} value={dia}>{diaSemanaLabels[dia]}</option>)}
            </select>
          </label>
          <div className="grid grid-cols-2 gap-3">
            <label className="block font-medium text-slate-700">Início<input required type="time" name="horaInicio" className={campoClass} defaultValue={editando?.horaInicio ?? '07:00'} /></label>
            <label className="block font-medium text-slate-700">Fim<input required type="time" name="horaFim" className={campoClass} defaultValue={editando?.horaFim ?? '07:50'} /></label>
          </div>
          <label className="block font-medium text-slate-700">Sala<input name="sala" maxLength={30} className={campoClass} placeholder="Opcional" defaultValue={editando?.sala ?? ''} /></label>
          {erro ? <p role="alert" className="rounded-lg bg-rose-50 p-3 text-rose-800">{erro}</p> : null}
          <div className="flex flex-wrap gap-2">
            <Button type="submit" disabled={salvando}>{salvando ? 'Salvando...' : editando ? 'Salvar alterações' : 'Incluir horário'}</Button>
            {editando ? <>
              <Button type="button" variant="secondary" onClick={limpar}>Cancelar</Button>
              <ConfirmDialog title="Remover horário" description={`Remover ${editando.disciplinaNome} de ${diaSemanaLabels[editando.diaSemana].toLowerCase()}, ${editando.horaInicio}–${editando.horaFim}?`}
                confirmLabel="Remover" trigger={<Button type="button" variant="danger">Remover</Button>} onConfirm={() => excluir(editando)} />
            </> : null}
          </div>
        </form>}
    </Card> : null}
  </div>;
}
