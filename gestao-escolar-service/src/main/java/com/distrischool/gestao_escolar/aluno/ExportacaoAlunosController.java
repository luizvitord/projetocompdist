package com.distrischool.gestao_escolar.aluno;

import com.distrischool.gestao_escolar.common.BuscaTexto;
import com.distrischool.gestao_escolar.common.UsuarioDoToken;
import com.distrischool.gestao_escolar.common.ValidacaoException;
import com.distrischool.gestao_escolar.relatorio.ArquivoRelatorio;
import com.distrischool.gestao_escolar.relatorio.FormatoRelatorio;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.time.Clock;
import java.time.LocalDate;

/**
 * Exportação de alunos em CSV ou PDF, com os mesmos filtros de {@code GET /api/alunos}. Só ADMIN (regra
 * do api-gateway, antes da regra geral das consultas). O arquivo é escrito direto na resposta,
 * página por página.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class ExportacaoAlunosController {

    private final ExportacaoAlunosService service;
    private final Clock clock;

    @GetMapping("/api/alunos/exportar")
    public ResponseEntity<StreamingResponseBody> exportar(
            @RequestParam String formato,
            @RequestParam(required = false) String nome,
            @RequestParam(required = false) String matricula,
            @RequestParam(required = false) Long turmaId,
            @RequestParam(required = false)
            @Size(max = BuscaTexto.TAMANHO_MAXIMO, message = BuscaTexto.MENSAGEM_TAMANHO) String busca,
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        FormatoRelatorio tipo = FormatoRelatorio.de(formato);
        if (tipo == FormatoRelatorio.JSON) {
            throw ValidacaoException.campo("formato", "deve ser csv ou pdf (a listagem em JSON é GET /api/alunos)");
        }
        ExportacaoAlunosService.Filtros filtros = new ExportacaoAlunosService.Filtros(nome, matricula, turmaId, busca);
        String usuario = UsuarioDoToken.id(authorization);
        String arquivo = ArquivoRelatorio.nome("alunos", LocalDate.now(clock), tipo);
        StreamingResponseBody corpo = saida -> {
            long inicio = System.nanoTime();
            long total = service.exportar(filtros, tipo, saida);
            // Auditoria sem dados pessoais: usuário, formato, quais filtros e quantos alunos
            log.info("Exportação de alunos pelo usuário {}: formato {}, filtros {}, {} alunos em {} ms",
                    usuario, tipo, filtros.resumoSemDadosPessoais(), total, (System.nanoTime() - inicio) / 1_000_000);
        };
        return ArquivoRelatorio.download(arquivo, tipo, corpo);
    }
}
