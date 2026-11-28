package com.distrischool.gestao_administrativa.relatorio;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * Resposta de download: {@code Content-Disposition: attachment; filename="<nome>-AAAAMMDD.<ext>"}
 * e o tipo do arquivo. {@code Cache-Control: no-store}: os relatórios podem ter dados pessoais.
 */
public final class ArquivoRelatorio {

    public static final MediaType TEXT_CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);
    private static final DateTimeFormatter DATA = DateTimeFormatter.BASIC_ISO_DATE;

    private ArquivoRelatorio() {
    }

    public static String nome(String base, LocalDate data, FormatoRelatorio formato) {
        return base + "-" + DATA.format(data) + "." + formato.name().toLowerCase(java.util.Locale.ROOT);
    }

    public static <T> ResponseEntity<T> download(String nomeArquivo, FormatoRelatorio formato, T corpo) {
        MediaType tipo = formato == FormatoRelatorio.PDF ? MediaType.APPLICATION_PDF : TEXT_CSV;
        return ResponseEntity.ok()
                .contentType(tipo)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(nomeArquivo, StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(corpo);
    }
}
