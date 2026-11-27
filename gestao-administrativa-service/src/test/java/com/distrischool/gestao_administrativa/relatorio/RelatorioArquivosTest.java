package com.distrischool.gestao_administrativa.relatorio;

import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Geradores de CSV e PDF dos relatórios. */
class RelatorioArquivosTest {

    private static String csv(List<List<Object>> linhas) {
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        try (CsvWriter csv = new CsvWriter(saida)) {
            linhas.forEach(csv::linha);
        }
        return new String(saida.toByteArray(), StandardCharsets.UTF_8);
    }

    @Test
    void csvComBomSeparadorPontoEVirgulaECrlf() {
        String texto = csv(List.of(List.of("Turma", "Carga (h)"), List.of("1A", new BigDecimal("12.50"))));

        assertThat(texto).startsWith("﻿");
        assertThat(texto.substring(1)).isEqualTo("Turma;Carga (h)\r\n1A;12,50\r\n");
    }

    @Test
    void csvEscapaAspasSeparadorEQuebraDeLinha() {
        assertThat(CsvWriter.celula("Ana \"Bia\"")).isEqualTo("\"Ana \"\"Bia\"\"\"");
        assertThat(CsvWriter.celula("Lima; Souza")).isEqualTo("\"Lima; Souza\"");
        assertThat(CsvWriter.celula("linha 1\nlinha 2")).isEqualTo("\"linha 1\nlinha 2\"");
        assertThat(CsvWriter.celula(" espaço ")).isEqualTo("\" espaço \"");
        assertThat(CsvWriter.celula(null)).isEmpty();
        assertThat(CsvWriter.celula("São José")).isEqualTo("São José");
    }

    @Test
    void csvProtegeContraInjecaoDeFormula() {
        assertThat(CsvWriter.celula("=HYPERLINK(\"http://x\")")).isEqualTo("\"'=HYPERLINK(\"\"http://x\"\")\"");
        assertThat(CsvWriter.celula("+55 11")).isEqualTo("'+55 11");
        assertThat(CsvWriter.celula("-2+3")).isEqualTo("'-2+3");
        assertThat(CsvWriter.celula("@SUM(A1)")).isEqualTo("'@SUM(A1)");
        // Depois do apóstrofo o tab já não está na ponta: sem aspas
        assertThat(CsvWriter.celula("\tTAB")).isEqualTo("'\tTAB");
        assertThat(CsvWriter.celula("\rCR")).isEqualTo("\"'\rCR\"");
        // Números continuam números, inclusive negativos; texto comum não muda
        assertThat(CsvWriter.celula(-5)).isEqualTo("-5");
        assertThat(CsvWriter.celula(new BigDecimal("-1.5"))).isEqualTo("-1,5");
        assertThat(CsvWriter.celula("Matemática")).isEqualTo("Matemática");
    }

    @Test
    void pdfValidoComTituloInformacoesLinhasENumeroDePagina() throws Exception {
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        try (PdfTabela pdf = new PdfTabela(saida, "DistriSchool – Teste", List.of("Gerado em 27/11/2026 12:00"),
                List.of("Código", "Nome"), new float[]{1, 3}, false)) {
            for (int i = 1; i <= 3; i++) {
                pdf.linha("C" + i, "Linha número " + i);
            }
            pdf.rodape(List.of("Total: 3"));
        }

        PdfReader leitor = new PdfReader(saida.toByteArray());
        String texto = new PdfTextExtractor(leitor).getTextFromPage(1);
        assertThat(leitor.getNumberOfPages()).isEqualTo(1);
        assertThat(texto).contains("DistriSchool – Teste", "Gerado em 27/11/2026 12:00", "Código", "Linha número 3",
                "Total: 3", "Página 1 de 1");
        leitor.close();
    }

    @Test
    void pdfComMuitasLinhasQuebraPaginaERepeteOCabecalho() throws Exception {
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        int total = 450;
        try (PdfTabela pdf = new PdfTabela(saida, "Relatório longo", List.of(), List.of("Código", "Nome"),
                new float[]{1, 3}, false)) {
            for (int i = 1; i <= total; i++) {
                pdf.linha("C" + i, "Linha " + i);
            }
        }

        PdfReader leitor = new PdfReader(saida.toByteArray());
        int paginas = leitor.getNumberOfPages();
        assertThat(paginas).isGreaterThan(1);
        PdfTextExtractor extrator = new PdfTextExtractor(leitor);
        int linhasEncontradas = 0;
        for (int pagina = 1; pagina <= paginas; pagina++) {
            String texto = extrator.getTextFromPage(pagina);
            // Cabeçalho da tabela e numeração em todas as páginas
            assertThat(texto).as("página " + pagina).contains("Código", "Página " + pagina + " de " + paginas);
            linhasEncontradas += (int) texto.lines().filter(l -> l.matches(".*\\bLinha \\d+.*")).count();
        }
        assertThat(linhasEncontradas).isEqualTo(total);
        leitor.close();
    }

    @Test
    void pdfSemLinhasAvisaQueNaoHaRegistros() throws Exception {
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        try (PdfTabela pdf = new PdfTabela(saida, "Vazio", List.of(), List.of("A"), new float[]{1}, true)) {
            assertThat(pdf.linhas()).isZero();
        }

        PdfReader leitor = new PdfReader(saida.toByteArray());
        assertThat(new PdfTextExtractor(leitor).getTextFromPage(1)).contains("Nenhum registro.");
        leitor.close();
    }

    @Test
    void formatoAceitaMaiusculasEPadraoJson() {
        assertThat(FormatoRelatorio.de("CSV")).isEqualTo(FormatoRelatorio.CSV);
        assertThat(FormatoRelatorio.de(" pdf ")).isEqualTo(FormatoRelatorio.PDF);
        assertThat(FormatoRelatorio.de(null)).isEqualTo(FormatoRelatorio.JSON);
    }
}
