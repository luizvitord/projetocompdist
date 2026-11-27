package com.distrischool.gestao_escolar.relatorio;

import com.distrischool.gestao_escolar.common.ValidacaoException;

import java.util.Locale;

/** Formato pedido em {@code ?formato=json|csv|pdf} (padrão json). */
public enum FormatoRelatorio {
    JSON, CSV, PDF;

    public static FormatoRelatorio de(String valor) {
        if (valor == null || valor.isBlank()) {
            return JSON;
        }
        try {
            return valueOf(valor.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw ValidacaoException.campo("formato", "deve ser json, csv ou pdf");
        }
    }
}
