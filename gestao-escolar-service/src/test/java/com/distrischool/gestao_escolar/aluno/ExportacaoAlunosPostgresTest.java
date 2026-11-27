package com.distrischool.gestao_escolar.aluno;

import com.distrischool.gestao_escolar.EscolaFixture;
import com.distrischool.gestao_escolar.PostgresJpaTest;
import com.distrischool.gestao_escolar.common.RelogioConfig;
import com.distrischool.gestao_escolar.relatorio.FormatoRelatorio;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exportação de alunos contra um PostgreSQL 17 real: colunas (sem dados de contato), filtros iguais
 * aos da listagem, PDF válido com uma linha por aluno e o tempo para ~5.000 alunos.
 */
@Import({ExportacaoAlunosService.class, RelogioConfig.class})
class ExportacaoAlunosPostgresTest extends PostgresJpaTest {

    @Autowired
    private ExportacaoAlunosService service;
    @Autowired
    private EntityManager em;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void dados() {
        EscolaFixture.criar(em);
        // Dados de contato que nunca podem aparecer na exportação
        jdbc.update("UPDATE aluno SET endereco = 'Rua Secreta, 1', telefone = '11988887777'");
    }

    private String csv(ExportacaoAlunosService.Filtros filtros) {
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        service.exportar(filtros, FormatoRelatorio.CSV, saida);
        return new String(saida.toByteArray(), StandardCharsets.UTF_8);
    }

    private static ExportacaoAlunosService.Filtros semFiltros() {
        return new ExportacaoAlunosService.Filtros(null, null, null, null);
    }

    @Test
    void csvTemSoAsColunasPermitidasComATurmaEASituacaoDaMatricula() {
        String texto = csv(semFiltros());

        assertThat(texto).startsWith("﻿Matrícula;Nome;Data de nascimento;Turma;Situação da matrícula\r\n");
        assertThat(texto.lines().skip(1).toList()).containsExactly(
                "2026000002;Ana Lúcia Prado;10/03/2012;1EM-2026;Ativa",
                "2026000001;João Conceição;10/03/2012;9A-2026;Ativa",
                "2025000003;Pedro Alves;10/03/2012;9A-2025;Concluída");
        assertThat(texto).doesNotContain("Rua Secreta", "11988887777", "@escola.com", "@exemplo.org");
    }

    @Test
    void usaOsMesmosFiltrosDaListagem() {
        assertThat(csv(new ExportacaoAlunosService.Filtros(null, null, 1L, null)).lines().skip(1))
                .containsExactly("2026000001;João Conceição;10/03/2012;9A-2026;Ativa");
        // Busca sem acento e sem diferenciar maiúsculas, como na listagem
        assertThat(csv(new ExportacaoAlunosService.Filtros(null, null, null, "LUCIA")).lines().skip(1))
                .containsExactly("2026000002;Ana Lúcia Prado;10/03/2012;1EM-2026;Ativa");
        assertThat(csv(new ExportacaoAlunosService.Filtros("nenhum", null, null, null)).lines()).hasSize(1);
    }

    @Test
    void alunoSemMatriculaEVigenteTemPrioridadeSobreAEncerrada() {
        jdbc.update("INSERT INTO aluno (matricula, nome, data_nascimento) VALUES ('2026000099', '=Zeca', '2011-01-01')");
        // Pedro (CONCLUIDA em 2025) ganha uma matrícula ATIVA em 2026: ela representa o aluno
        Long pedro = jdbc.queryForObject("SELECT id FROM aluno WHERE matricula = '2025000003'", Long.class);
        jdbc.update("INSERT INTO matricula (aluno_id, turma_id, ano_letivo, status, data_matricula) VALUES (?, 2, 2026, 'ATIVA', '2026-02-01')", pedro);

        List<String> linhas = csv(semFiltros()).lines().skip(1).toList();

        assertThat(linhas).contains("2025000003;Pedro Alves;10/03/2012;1EM-2026;Ativa");
        // Sem matrícula, e com o nome protegido contra injeção de fórmula
        assertThat(linhas).contains("2026000099;'=Zeca;01/01/2011;;Sem matrícula");
    }

    @Test
    void pdfValidoComUmaLinhaPorAlunoEOsFiltrosNoCabecalho() throws Exception {
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        long total = service.exportar(new ExportacaoAlunosService.Filtros(null, null, 1L, null), FormatoRelatorio.PDF, saida);

        PdfReader leitor = new PdfReader(saida.toByteArray());
        // O total de páginas vem de um template, que a extração de texto põe em outra linha
        String texto = new PdfTextExtractor(leitor).getTextFromPage(1).replaceAll("\\s+", " ");
        assertThat(total).isEqualTo(1);
        assertThat(texto).contains("DistriSchool – Alunos", "Gerado em", "Filtros: turma 9A-2026", "Matrícula",
                "João Conceição", "Total: 1 aluno", "Página 1 de 1");
        assertThat(texto).doesNotContain("Ana Lúcia", "Rua Secreta");
        leitor.close();
    }

    /** Meta: ~5.000 alunos em menos de 2 s, lendo em páginas e escrevendo por streaming. */
    @Test
    void cincoMilAlunosEmMenosDeDoisSegundosNosDoisFormatos() throws Exception {
        List<Object[]> alunos = new ArrayList<>();
        for (int i = 0; i < 5_000; i++) {
            alunos.add(new Object[]{String.format("2026%06d", 100_000 + i), "Aluno Volume " + String.format("%05d", i)});
        }
        jdbc.batchUpdate("INSERT INTO aluno (matricula, nome, data_nascimento) VALUES (?, ?, '2012-05-05')", alunos);
        jdbc.update("""
                INSERT INTO matricula (aluno_id, turma_id, ano_letivo, status, data_matricula)
                SELECT id, 1, 2026, 'ATIVA', '2026-02-01' FROM aluno WHERE nome LIKE 'Aluno Volume %'
                """);
        // Aquece a JVM (classes do OpenPDF e do Hibernate) fora da medição
        service.exportar(new ExportacaoAlunosService.Filtros(null, null, null, "Ana"), FormatoRelatorio.PDF, new ByteArrayOutputStream());

        for (FormatoRelatorio formato : List.of(FormatoRelatorio.CSV, FormatoRelatorio.PDF)) {
            ByteArrayOutputStream saida = new ByteArrayOutputStream();
            long inicio = System.nanoTime();
            long total = service.exportar(semFiltros(), formato, saida);
            long ms = (System.nanoTime() - inicio) / 1_000_000;

            assertThat(total).as(formato.name()).isEqualTo(5_003);
            assertThat(ms).as(formato + " levou " + ms + " ms").isLessThan(2_000);
            if (formato == FormatoRelatorio.PDF) {
                PdfReader leitor = new PdfReader(saida.toByteArray());
                PdfTextExtractor extrator = new PdfTextExtractor(leitor);
                Pattern matricula = Pattern.compile("\\b20\\d{8}\\b");
                int linhas = 0;
                for (int pagina = 1; pagina <= leitor.getNumberOfPages(); pagina++) {
                    Matcher m = matricula.matcher(extrator.getTextFromPage(pagina));
                    while (m.find()) linhas++;
                }
                assertThat(linhas).isEqualTo(5_003);
                leitor.close();
            }
        }
    }
}
