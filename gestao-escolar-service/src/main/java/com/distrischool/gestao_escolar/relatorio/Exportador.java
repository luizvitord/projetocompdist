package com.distrischool.gestao_escolar.relatorio;

import org.springframework.http.ResponseEntity;

import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Monta a resposta de um relatório pequeno (uma tabela) em JSON, CSV ou PDF a partir do mesmo
 * conteúdo: as colunas, as linhas já como texto e, no PDF, as informações do cabeçalho e os totais.
 */
public final class Exportador {

    private static final DateTimeFormatter GERADO_EM = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private Exportador() {
    }

    /**
     * @param linhasCsv valores das células (números ficam números no CSV)
     * @param linhasPdf o mesmo conteúdo formatado para leitura
     */
    public record Tabela(String titulo, List<String> informacoes, List<String> colunas, float[] larguras,
                         List<List<Object>> linhasCsv, List<List<String>> linhasPdf, List<String> totais) {
    }

    public static ResponseEntity<?> responder(FormatoRelatorio formato, Object json, String nomeBase, Clock clock,
                                              java.util.function.Supplier<Tabela> tabela) {
        if (formato == FormatoRelatorio.JSON) {
            return ResponseEntity.ok(json);
        }
        Tabela t = tabela.get();
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        if (formato == FormatoRelatorio.CSV) {
            try (CsvWriter csv = new CsvWriter(saida)) {
                csv.linha(t.colunas());
                t.linhasCsv().forEach(csv::linha);
            }
        } else {
            List<String> informacoes = new ArrayList<>(t.informacoes());
            informacoes.add("Gerado em " + GERADO_EM.format(LocalDateTime.now(clock)));
            try (PdfTabela pdf = new PdfTabela(saida, t.titulo(), informacoes, t.colunas(), t.larguras(), t.colunas().size() > 6)) {
                t.linhasPdf().forEach(pdf::linha);
                if (!t.totais().isEmpty()) {
                    pdf.rodape(t.totais());
                }
            }
        }
        return ArquivoRelatorio.download(ArquivoRelatorio.nome(nomeBase, LocalDate.now(clock), formato), formato,
                saida.toByteArray());
    }

    /** Número decimal com vírgula para o PDF; vazio quando não há valor. */
    public static String decimal(java.math.BigDecimal valor) {
        return valor == null ? "—" : valor.toPlainString().replace('.', ',');
    }
}
