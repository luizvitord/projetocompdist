package com.distrischool.notificacao.email;

import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;

/** Texto e HTML de uma mensagem multipart montada pelo MimeMessageHelper, para conferir nos testes. */
record PartesEmail(String texto, String html) {

    static PartesEmail de(MimeMessage mensagem) throws Exception {
        // Os cabeçalhos (Content-Type de cada parte) só existem depois do saveChanges, como no envio
        mensagem.saveChanges();
        String[] partes = new String[2];
        coletar(mensagem, partes);
        return new PartesEmail(partes[0], partes[1]);
    }

    private static void coletar(Part parte, String[] partes) throws Exception {
        Object conteudo = parte.getContent();
        if (conteudo instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart filha = multipart.getBodyPart(i);
                coletar(filha, partes);
            }
        } else if (parte.isMimeType("text/plain")) {
            partes[0] = (String) conteudo;
        } else if (parte.isMimeType("text/html")) {
            partes[1] = (String) conteudo;
        }
    }
}
