import { useState } from 'react';
import { TurmaCombobox } from '../../components/busca/TurmaCombobox';
import type { CargaHorariaProfessores, DesempenhoTurma, FrequenciaTurma, OcupacaoTurmas, VisaoGeral } from '../../types/relatorios';
import type { Turma } from '../../types/turma';
import { numero, RelatorioCard, TabelaRelatorio } from './RelatorioCard';

const campoClass = 'mt-1 w-full rounded-lg border border-slate-300 bg-white px-3 py-2';
const anoAtual = new Date().getFullYear();

function AnoLetivo({ valor, onChange, id }: { valor: number; onChange: (ano: number) => void; id: string }) {
  return <label htmlFor={id} className="block font-medium text-slate-700">Ano letivo
    <input id={id} type="number" min={2000} max={2100} value={valor} className={campoClass}
      onChange={(event) => { const ano = Number(event.target.value); if (ano >= 2000 && ano <= 2100) onChange(ano); }} />
  </label>;
}

/** Indicadores da escola no ano letivo (também usados no painel inicial). */
export function IndicadoresVisaoGeral({ dados }: { dados: VisaoGeral }) {
  const itens: [string, string][] = [
    ['Alunos cadastrados', String(dados.alunos)], ['Turmas no ano', String(dados.turmas)],
    ['Professores', dados.professores === null ? 'indisponível' : String(dados.professores)],
    ['Disciplinas ativas', dados.disciplinas === null ? 'indisponível' : String(dados.disciplinas)],
    ['Matrículas ativas', String(dados.matriculasAtivas)],
    ['Frequência média', dados.frequenciaMedia === null ? '—' : `${numero(dados.frequenciaMedia)}%`],
    ['Média geral (0 a 10)', numero(dados.mediaGeral)]
  ];
  return <>
    <dl className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">{itens.map(([rotulo, valor]) => <div key={rotulo} className="rounded-lg bg-slate-50 p-3">
      <dt className="text-xs uppercase text-slate-500">{rotulo}</dt><dd className="text-xl font-bold text-navy">{valor}</dd>
    </div>)}</dl>
    {dados.dadosAdministrativosDisponiveis ? null : <p className="mt-2 text-xs text-amber-800">Professores e disciplinas indisponíveis no momento (serviço de gestão administrativa fora do ar).</p>}
  </>;
}

/** Relatórios gerais (só coordenação): pré-visualização e exportação em CSV e PDF. */
export function RelatoriosPage() {
  const [anoVisao, setAnoVisao] = useState(anoAtual);
  const [anoOcupacao, setAnoOcupacao] = useState(anoAtual);
  const [anoCarga, setAnoCarga] = useState(anoAtual);
  const [turmaFrequencia, setTurmaFrequencia] = useState<Turma | null>(null);
  const [periodo, setPeriodo] = useState({ inicio: '', fim: '' });
  const [turmaDesempenho, setTurmaDesempenho] = useState<Turma | null>(null);
  const [disciplinaDesempenho, setDisciplinaDesempenho] = useState('');

  return <section className="space-y-5">
    <header><h1 className="text-2xl font-bold text-navy">Relatórios</h1><p className="text-slate-600">Pré-visualize e exporte em CSV ou PDF. Os arquivos usam os filtros de cada cartão.</p></header>

    <RelatorioCard<VisaoGeral> titulo="Visão geral da escola" descricao="Totais de alunos, turmas, professores e disciplinas, matrículas ativas, frequência média e média geral."
      caminho="/relatorios/visao-geral" query={{ anoLetivo: anoVisao }} filtros={<AnoLetivo id="ano-visao" valor={anoVisao} onChange={setAnoVisao} />}>
      {(dados) => <IndicadoresVisaoGeral dados={dados} />}
    </RelatorioCard>

    <RelatorioCard<FrequenciaTurma> titulo="Frequência por turma" descricao="Aulas, presenças, faltas, atrasos e percentual de cada aluno."
      caminho="/frequencias/relatorio" pronto={turmaFrequencia !== null} aviso="Escolha a turma para gerar o relatório."
      query={{ turmaId: turmaFrequencia?.id, dataInicio: periodo.inicio || undefined, dataFim: periodo.fim || undefined }}
      filtros={<>
        <div className="sm:col-span-2 lg:col-span-1"><TurmaCombobox name="turmaFrequencia" onSelect={setTurmaFrequencia} /></div>
        <label className="block font-medium text-slate-700">De<input type="date" className={campoClass} value={periodo.inicio} onChange={(e) => setPeriodo((p) => ({ ...p, inicio: e.target.value }))} /></label>
        <label className="block font-medium text-slate-700">Até<input type="date" className={campoClass} value={periodo.fim} onChange={(e) => setPeriodo((p) => ({ ...p, fim: e.target.value }))} /></label>
      </>}>
      {(dados) => <TabelaRelatorio colunas={['Matrícula', 'Nome', 'Aulas', 'Presenças', 'Faltas', 'Atrasos', 'Frequência']}
        vazio="Nenhuma chamada no período."
        linhas={dados.alunos.map((a) => [a.numeroMatricula, a.nome, a.totalAulas, a.presencas, a.faltas, a.atrasos,
          <span key="f" className={a.abaixoDoMinimo ? 'font-semibold text-rose-700' : ''}>{numero(a.percentual)}%{a.abaixoDoMinimo ? ' (abaixo do mínimo)' : ''}</span>])} />}
    </RelatorioCard>

    <RelatorioCard<DesempenhoTurma> titulo="Desempenho por turma e disciplina" descricao="Média da turma, maior e menor média, aprovados, em recuperação e reprovados (mesmas regras do boletim)."
      caminho="/relatorios/desempenho" pronto={turmaDesempenho !== null} aviso="Escolha a turma para gerar o relatório."
      query={{ turmaId: turmaDesempenho?.id, disciplinaId: disciplinaDesempenho || undefined }}
      filtros={<>
        <div className="sm:col-span-2 lg:col-span-1"><TurmaCombobox name="turmaDesempenho" onSelect={(turma) => { setTurmaDesempenho(turma); setDisciplinaDesempenho(''); }} /></div>
        <label className="block font-medium text-slate-700">Disciplina
          <select className={campoClass} value={disciplinaDesempenho} disabled={!turmaDesempenho} onChange={(e) => setDisciplinaDesempenho(e.target.value)}>
            <option value="">Todas</option>
            {(turmaDesempenho?.disciplinas ?? []).map((d) => <option key={d.disciplinaId} value={d.disciplinaId}>{d.codigo} — {d.nome}</option>)}
          </select>
        </label>
      </>}>
      {(dados) => <TabelaRelatorio colunas={['Disciplina', 'Alunos', 'Média da turma', 'Maior', 'Menor', 'Aprovados', 'Em recuperação', 'Reprovados', 'Sem notas']}
        vazio="Nenhuma disciplina com avaliações nesta turma."
        linhas={dados.disciplinas.map((d) => [d.nome, d.alunos, numero(d.mediaTurma), numero(d.maiorMedia), numero(d.menorMedia), d.aprovados, d.emRecuperacao, d.reprovados, d.semNotas])} />}
    </RelatorioCard>

    <RelatorioCard<OcupacaoTurmas> titulo="Ocupação das turmas" descricao="Matrículas ativas × capacidade e vagas restantes."
      caminho="/relatorios/ocupacao" query={{ anoLetivo: anoOcupacao }} filtros={<AnoLetivo id="ano-ocupacao" valor={anoOcupacao} onChange={setAnoOcupacao} />}>
      {(dados) => <TabelaRelatorio colunas={['Turma', 'Nome', 'Turno', 'Capacidade', 'Matriculados', 'Vagas', 'Ocupação']}
        vazio={`Nenhuma turma em ${dados.anoLetivo}.`}
        linhas={dados.turmas.map((t) => [t.codigo, t.nome, t.turno, t.capacidade ?? 'sem limite', t.matriculados, t.vagas ?? '—',
          t.percentualOcupacao === null ? '—' : `${numero(t.percentualOcupacao, 1)}%`])} />}
    </RelatorioCard>

    <RelatorioCard<CargaHorariaProfessores> titulo="Carga horária dos professores" descricao="Turmas, disciplinas, aulas por semana e carga horária semanal de cada professor, pela grade de horários."
      caminho="/relatorios/carga-horaria" query={{ anoLetivo: anoCarga }} filtros={<AnoLetivo id="ano-carga" valor={anoCarga} onChange={setAnoCarga} />}>
      {(dados) => <TabelaRelatorio colunas={['Professor', 'Turmas', 'Disciplinas', 'Aulas por semana', 'Carga semanal']}
        vazio="Nenhum professor cadastrado."
        linhas={dados.professores.map((p) => [p.professorNome, p.turmas, p.disciplinas, p.aulasPorSemana, p.cargaHorariaSemanal])} />}
    </RelatorioCard>
  </section>;
}
