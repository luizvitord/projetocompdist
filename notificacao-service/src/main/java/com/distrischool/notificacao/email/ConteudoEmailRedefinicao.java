package com.distrischool.notificacao.email;

import org.springframework.web.util.HtmlUtils;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Assunto e corpo (texto e HTML) do e-mail de redefinição de senha. */
public record ConteudoEmailRedefinicao(String assunto, String texto, String html) {

    public static final String ASSUNTO = "DistriSchool – redefinição de senha";

    private static final DateTimeFormatter FORMATO = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm");

    public static ConteudoEmailRedefinicao de(PasswordResetRequestedMessage evento, ZoneId fuso) {
        String nome = evento.nome() != null && !evento.nome().isBlank() ? evento.nome().trim() : "usuário";
        String expiracao = FORMATO.format(evento.expiraEm().atZone(fuso));
        String link = evento.linkRedefinicao();

        String texto = """
                Olá, %s.

                Recebemos um pedido para redefinir a senha da sua conta no DistriSchool.
                Para criar uma nova senha, abra o link abaixo:

                %s

                O link vale até %s e só pode ser usado uma vez.
                Se você não fez este pedido, ignore este e-mail: sua senha continua a mesma.
                """.formatted(nome, link, expiracao);

        String linkHtml = HtmlUtils.htmlEscape(link);
        String html = """
                <!doctype html>
                <html lang="pt-BR">
                <body style="margin:0;padding:24px;background:#f1f5f9;font-family:Arial,Helvetica,sans-serif;color:#0f172a">
                  <table role="presentation" width="100%%" cellpadding="0" cellspacing="0">
                    <tr><td align="center">
                      <table role="presentation" width="560" cellpadding="0" cellspacing="0"
                             style="max-width:560px;background:#ffffff;border-radius:12px;padding:32px">
                        <tr><td>
                          <p style="margin:0;font-size:12px;font-weight:bold;letter-spacing:2px;color:#0f766e">DISTRISCHOOL</p>
                          <h1 style="margin:12px 0 16px;font-size:22px;color:#1e293b">Redefinição de senha</h1>
                          <p>Olá, %s.</p>
                          <p>Recebemos um pedido para redefinir a senha da sua conta no DistriSchool.</p>
                          <p style="margin:24px 0">
                            <a href="%s" style="display:inline-block;background:#0f766e;color:#ffffff;text-decoration:none;
                               padding:12px 20px;border-radius:8px;font-weight:bold">Criar nova senha</a>
                          </p>
                          <p style="font-size:13px;color:#475569">Se o botão não funcionar, copie e cole este endereço no navegador:<br>
                            <a href="%s" style="color:#0f766e;word-break:break-all">%s</a></p>
                          <p style="font-size:13px;color:#475569">O link vale até <strong>%s</strong> e só pode ser usado uma vez.
                            Se você não fez este pedido, ignore este e-mail: sua senha continua a mesma.</p>
                        </td></tr>
                      </table>
                    </td></tr>
                  </table>
                </body>
                </html>
                """.formatted(HtmlUtils.htmlEscape(nome), linkHtml, linkHtml, linkHtml, expiracao);

        return new ConteudoEmailRedefinicao(ASSUNTO, texto, html);
    }
}
