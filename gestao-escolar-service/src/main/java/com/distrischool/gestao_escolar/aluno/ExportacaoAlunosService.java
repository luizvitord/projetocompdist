package com.distrischool.gestao_escolar.aluno;

import com.distrischool.gestao_escolar.matricula.Matricula;
import com.distrischool.gestao_escolar.matricula.MatriculaRepository;
import com.distrischool.gestao_escolar.matricula.StatusMatricula;
import com.distrischool.gestao_escolar.relatorio.CsvWriter;
import com.distrischool.gestao_escolar.relatorio.FormatoRelatorio;
import com.distrischool.gestao_escolar.relatorio.PdfTabela;
import com.distrischool.gestao_escolar.turma.TurmaReplica;
import com.distrischool.gestao_escolar.turma.TurmaReplicaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.io.OutputStream;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Exportação da listagem de alunos em CSV ou PDF, com os mesmos filtros da listagem.
 * <p>
 * <b>Volume</b>: lê em páginas de {@value #TAMANHO_PAGINA} alunos (mais uma consulta das matrículas e
 * uma das turmas por página) e escreve cada página direto na resposta, então a memória não cresce com
 * o número de alunos. <b>LGPD</b>: só matrícula, nome, data de nascimento, turma e situação da
 * matrícula; nunca endereço, telefone ou e-mail.
 */
@Service
@RequiredArgsConstructor
public class ExportacaoAlunosService {

    static final int TAMANHO_PAGINA = 500;
    static final List<String> COLUNAS = List.of("Matrícula", "Nome", "Data de nascimento", "Turma", "Situação da matrícula");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter GERADO_EM = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final Sort ORDEM = Sort.by("nome", "id");
    private static final Map<StatusMatricula, String> SITUACOES = new EnumMap<>(Map.of(
            StatusMatricula.ATIVA, "Ativa", StatusMatricula.TRANCADA, "Trancada", StatusMatricula.CANCELADA, "Cancelada",
            StatusMatricula.CONCLUIDA, "Concluída", StatusMatricula.TRANSFERIDA, "Transferida"));
    /** Matrícula que representa o aluno: a vigente (ativa ou trancada) mais recente, senão a mais recente. */
    private static final Comparator<Matricula> MAIS_REPRESENTATIVA = Comparator
            .comparing((Matricula m) -> StatusMatricula.VIGENTES.contains(m.getStatus()))
            .thenComparing(Matricula::getAnoLetivo)
            .thenComparing(Matricula::getId);

    private final AlunoRepository alunoRepository;
    private final MatriculaRepository matriculaRepository;
    private final TurmaReplicaRepository turmaRepository;
    private final Clock clock;

    /** Filtros da listagem; {@code descricao} vai no cabeçalho do PDF. */
    public record Filtros(String nome, String matricula, Long turmaId, String busca) {

        Specification<Aluno> especificacao() {
            return AlunoService.filtros(nome, matricula, turmaId, busca);
        }

        String descricao(Function<Long, String> codigoTurma) {
            List<String> partes = new ArrayList<>();
            if (busca != null && !busca.isBlank()) partes.add("busca \"" + busca.trim() + "\"");
            if (nome != null && !nome.isBlank()) partes.add("nome \"" + nome.trim() + "\"");
            if (matricula != null && !matricula.isBlank()) partes.add("matrícula " + matricula.trim());
            if (turmaId != null) partes.add("turma " + codigoTurma.apply(turmaId));
            return partes.isEmpty() ? "nenhum (todos os alunos)" : String.join(", ", partes);
        }

        /** Para o log: quais filtros foram usados, sem o texto digitado (pode ser o nome de um aluno). */
        public String resumoSemDadosPessoais() {
            List<String> usados = new ArrayList<>();
            if (busca != null && !busca.isBlank()) usados.add("busca");
            if (nome != null && !nome.isBlank()) usados.add("nome");
            if (matricula != null && !matricula.isBlank()) usados.add("matricula");
            if (turmaId != null) usados.add("turmaId=" + turmaId);
            return usados.isEmpty() ? "nenhum" : String.join(",", usados);
        }
    }

    /** Uma linha da exportação, já com o texto de cada coluna. */
    record Linha(String matricula, String nome, String dataNascimento, String turma, String situacao) {
        List<String> celulas() {
            return List.of(matricula, nome, dataNascimento, turma, situacao);
        }
    }

    /** Escreve a exportação e devolve quantos alunos foram exportados. */
    public long exportar(Filtros filtros, FormatoRelatorio formato, OutputStream saida) {
        if (formato == FormatoRelatorio.CSV) {
            try (CsvWriter csv = new CsvWriter(saida)) {
                csv.linha(COLUNAS);
                return percorrer(filtros, linha -> csv.linha(linha.celulas()), csv::flush);
            }
        }
        List<String> cabecalho = List.of(
                "Gerado em " + GERADO_EM.format(LocalDateTime.now(clock)),
                "Filtros: " + filtros.descricao(this::codigoTurma));
        try (PdfTabela pdf = new PdfTabela(saida, "DistriSchool – Alunos", cabecalho, COLUNAS,
                new float[]{2.2f, 5, 2.2f, 2.2f, 2.4f}, true)) {
            long total = percorrer(filtros, linha -> pdf.linha(linha.celulas()), () -> { });
            pdf.rodape(List.of("Total: " + total + (total == 1 ? " aluno" : " alunos")));
            return total;
        }
    }

    private long percorrer(Filtros filtros, java.util.function.Consumer<Linha> escrever, Runnable fimDaPagina) {
        Specification<Aluno> spec = filtros.especificacao();
        long total = 0;
        int numero = 0;
        Slice<Aluno> pagina;
        do {
            pagina = alunoRepository.findAll(spec, PageRequest.of(numero++, TAMANHO_PAGINA, ORDEM));
            for (Linha linha : linhas(pagina.getContent())) {
                escrever.accept(linha);
                total++;
            }
            fimDaPagina.run();
        } while (pagina.hasNext());
        return total;
    }

    /** Matrícula e turma de cada aluno da página, com uma consulta para cada. */
    List<Linha> linhas(List<Aluno> alunos) {
        if (alunos.isEmpty()) {
            return List.of();
        }
        Map<Long, Matricula> matriculas = matriculaRepository.findByAlunoIdIn(alunos.stream().map(Aluno::getId).toList())
                .stream()
                .collect(Collectors.toMap(Matricula::getAlunoId, Function.identity(),
                        (a, b) -> MAIS_REPRESENTATIVA.compare(a, b) >= 0 ? a : b));
        Set<Long> turmaIds = new HashSet<>();
        matriculas.values().forEach(m -> turmaIds.add(m.getTurmaId()));
        Map<Long, String> turmas = turmaRepository.findAllById(turmaIds).stream()
                .collect(Collectors.toMap(TurmaReplica::getId, TurmaReplica::getCodigo));

        return alunos.stream().map(aluno -> {
            Matricula matricula = matriculas.get(aluno.getId());
            String turma = matricula == null ? "" : turmas.getOrDefault(matricula.getTurmaId(), "turma #" + matricula.getTurmaId());
            String situacao = matricula == null ? "Sem matrícula" : SITUACOES.get(matricula.getStatus());
            return new Linha(aluno.getMatricula(), aluno.getNome(),
                    aluno.getDataNascimento() != null ? DATA.format(aluno.getDataNascimento()) : "", turma, situacao);
        }).toList();
    }

    private String codigoTurma(Long turmaId) {
        return turmaRepository.findById(turmaId).map(TurmaReplica::getCodigo).orElse("#" + turmaId);
    }

}
