package com.distrischool.gestao_administrativa.relatorio;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/**
 * CSV para abrir certo no Excel em português: UTF-8 com BOM, separador {@code ;}, linhas com CRLF,
 * aspas e escapes da RFC 4180 e decimais com vírgula. Escreve direto no {@link OutputStream} (sem
 * guardar o arquivo inteiro na memória).
 * <p>
 * <b>Injeção de fórmula</b>: um texto que começa com {@code =}, {@code +}, {@code -}, {@code @},
 * tab ou CR ganha um apóstrofo na frente, para a planilha não o executar como fórmula. Números
 * ({@link Number}) são escritos como números, inclusive os negativos.
 */
public final class CsvWriter implements AutoCloseable {

    static final char SEPARADOR = ';';
    static final String FIM_DE_LINHA = "\r\n";
    private static final char BOM = '﻿';

    private final Writer writer;

    public CsvWriter(OutputStream out) {
        this.writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        escrever(String.valueOf(BOM));
    }

    public CsvWriter linha(Object... valores) {
        return linha(Arrays.asList(valores));
    }

    public CsvWriter linha(List<?> valores) {
        StringBuilder texto = new StringBuilder();
        for (int i = 0; i < valores.size(); i++) {
            if (i > 0) {
                texto.append(SEPARADOR);
            }
            texto.append(celula(valores.get(i)));
        }
        escrever(texto.append(FIM_DE_LINHA).toString());
        return this;
    }

    /** Uma célula já formatada: nulo vira vazio, número com vírgula decimal, texto protegido e escapado. */
    static String celula(Object valor) {
        if (valor == null) {
            return "";
        }
        if (valor instanceof BigDecimal decimal) {
            return decimal.toPlainString().replace('.', ',');
        }
        if (valor instanceof Double || valor instanceof Float) {
            return BigDecimal.valueOf(((Number) valor).doubleValue()).toPlainString().replace('.', ',');
        }
        if (valor instanceof Number) {
            return valor.toString();
        }
        return escapar(protegerFormula(valor.toString()));
    }

    static String protegerFormula(String texto) {
        if (!texto.isEmpty() && "=+-@\t\r".indexOf(texto.charAt(0)) >= 0) {
            return "'" + texto;
        }
        return texto;
    }

    static String escapar(String texto) {
        boolean precisaAspas = texto.indexOf(SEPARADOR) >= 0 || texto.indexOf('"') >= 0
                || texto.indexOf('\n') >= 0 || texto.indexOf('\r') >= 0
                || (!texto.isEmpty() && (Character.isWhitespace(texto.charAt(0))
                || Character.isWhitespace(texto.charAt(texto.length() - 1))));
        if (!precisaAspas) {
            return texto;
        }
        return '"' + texto.replace("\"", "\"\"") + '"';
    }

    private void escrever(String texto) {
        try {
            writer.write(texto);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    public void flush() {
        try {
            writer.flush();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /** Descarrega o que falta; não fecha o {@link OutputStream} de quem chamou. */
    @Override
    public void close() {
        flush();
    }
}
