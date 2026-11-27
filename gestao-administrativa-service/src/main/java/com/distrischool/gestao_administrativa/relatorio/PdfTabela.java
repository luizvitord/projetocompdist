package com.distrischool.gestao_administrativa.relatorio;

import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.FontFactory;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.ColumnText;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfPageEventHelper;
import org.openpdf.text.pdf.PdfTemplate;
import org.openpdf.text.pdf.PdfWriter;

import java.awt.Color;
import java.io.OutputStream;
import java.util.List;

/**
 * Relatório em PDF (OpenPDF) com um cabeçalho (título e linhas de informação, como data de geração e
 * filtros) e uma tabela. O cabeçalho da tabela se repete em cada página e o rodapé traz
 * "Página N de M".
 * <p>
 * As linhas são escritas aos poucos: a cada {@value #LINHAS_POR_BLOCO} linhas a parte pronta da
 * tabela vai para o documento e sai da memória, então milhares de linhas não ficam acumuladas.
 * As fontes são as padrão do PDF (Helvetica, Cp1252), que cobrem o português.
 */
public final class PdfTabela implements AutoCloseable {

    static final int LINHAS_POR_BLOCO = 200;

    private static final Color COR_CABECALHO = new Color(15, 118, 110);
    private static final Color COR_ZEBRA = new Color(241, 245, 249);

    private final Document document;
    private final PdfTable tabela;
    private final Font fonteCelula = fonte(9, Font.NORMAL, Color.BLACK);
    private int linhasNoBloco;
    private int linhas;

    /**
     * @param titulo      título do relatório (ex.: "DistriSchool – Alunos")
     * @param informacoes linhas abaixo do título (data e hora de geração, filtros aplicados...)
     * @param colunas     cabeçalho da tabela
     * @param larguras    largura relativa de cada coluna
     * @param paisagem    página A4 deitada (tabelas largas)
     */
    public PdfTabela(OutputStream out, String titulo, List<String> informacoes, List<String> colunas,
                     float[] larguras, boolean paisagem) {
        document = new Document(paisagem ? PageSize.A4.rotate() : PageSize.A4, 36, 36, 40, 48);
        PdfWriter writer = PdfWriter.getInstance(document, out);
        writer.setPageEvent(new Rodape());
        document.addTitle(titulo);
        document.addCreator("DistriSchool");
        document.open();

        Paragraph cabecalho = new Paragraph(titulo, fonte(16, Font.BOLD, new Color(30, 41, 59)));
        cabecalho.setSpacingAfter(4);
        document.add(cabecalho);
        Font fonteInfo = fonte(9, Font.NORMAL, new Color(71, 85, 105));
        for (String informacao : informacoes) {
            document.add(new Paragraph(informacao, fonteInfo));
        }

        tabela = new PdfTable(larguras);
        Font fonteTitulo = fonte(9, Font.BOLD, Color.WHITE);
        for (String coluna : colunas) {
            PdfPCell celula = new PdfPCell(new Phrase(coluna, fonteTitulo));
            celula.setBackgroundColor(COR_CABECALHO);
            celula.setPadding(5);
            tabela.addCell(celula);
        }
    }

    public PdfTabela linha(List<String> celulas) {
        for (String valor : celulas) {
            PdfPCell celula = new PdfPCell(new Phrase(valor == null ? "" : valor, fonteCelula));
            celula.setPadding(4);
            if (linhas % 2 == 1) {
                celula.setBackgroundColor(COR_ZEBRA);
            }
            tabela.addCell(celula);
        }
        linhas++;
        if (++linhasNoBloco >= LINHAS_POR_BLOCO) {
            document.add(tabela);
            linhasNoBloco = 0;
        }
        return this;
    }

    public PdfTabela linha(String... celulas) {
        return linha(List.of(celulas));
    }

    /** Linhas de texto depois da tabela (ex.: totais). Encerra a tabela. */
    public void rodape(List<String> textos) {
        concluirTabela();
        Font fonte = fonte(10, Font.BOLD, new Color(30, 41, 59));
        for (String texto : textos) {
            Paragraph paragrafo = new Paragraph(texto, fonte);
            paragrafo.setSpacingBefore(4);
            document.add(paragrafo);
        }
    }

    public int linhas() {
        return linhas;
    }

    @Override
    public void close() {
        concluirTabela();
        if (linhas == 0) {
            document.add(new Paragraph("Nenhum registro.", fonteCelula));
        }
        document.close();
    }

    private void concluirTabela() {
        if (!tabela.concluida) {
            tabela.setComplete(true);
            document.add(tabela);
            tabela.concluida = true;
        }
    }

    private static Font fonte(float tamanho, int estilo, Color cor) {
        return FontFactory.getFont(FontFactory.HELVETICA, BaseFont.CP1252, BaseFont.NOT_EMBEDDED, tamanho, estilo, cor);
    }

    /** Tabela que repete o cabeçalho e é escrita aos poucos ({@code complete=false}). */
    private static final class PdfTable extends PdfPTable {
        private boolean concluida;

        PdfTable(float[] larguras) {
            super(larguras);
            setWidthPercentage(100);
            setHeaderRows(1);
            setSpacingBefore(10);
            setComplete(false);
        }
    }

    /** "Página N de M": o total só é conhecido no fim, então vai num template preenchido no fechamento. */
    private static final class Rodape extends PdfPageEventHelper {
        private PdfTemplate total;
        private final BaseFont fonte = FontFactory.getFont(FontFactory.HELVETICA, BaseFont.CP1252, BaseFont.NOT_EMBEDDED)
                .getBaseFont();

        @Override
        public void onOpenDocument(PdfWriter writer, Document document) {
            total = writer.getDirectContent().createTemplate(40, 12);
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            PdfContentByte canvas = writer.getDirectContent();
            Rectangle pagina = document.getPageSize();
            String texto = "Página " + writer.getPageNumber() + " de ";
            float largura = fonte.getWidthPoint(texto, 8);
            float x = pagina.getRight(document.rightMargin()) - largura - 16;
            float y = pagina.getBottom(24);
            canvas.beginText();
            canvas.setFontAndSize(fonte, 8);
            canvas.setTextMatrix(x, y);
            canvas.showText(texto);
            canvas.endText();
            canvas.addTemplate(total, x + largura, y);
            ColumnText.showTextAligned(canvas, Element.ALIGN_LEFT,
                    new Phrase("DistriSchool", fonte(8, Font.NORMAL, new Color(100, 116, 139))),
                    pagina.getLeft(document.leftMargin()), y, 0);
        }

        @Override
        public void onCloseDocument(PdfWriter writer, Document document) {
            total.beginText();
            total.setFontAndSize(fonte, 8);
            total.setTextMatrix(0, 0);
            // No fechamento o contador já passou da última página
            total.showText(String.valueOf(writer.getPageNumber() - 1));
            total.endText();
        }
    }
}
