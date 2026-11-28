package com.distrischool.gestao_escolar.avaliacao;

import com.distrischool.gestao_escolar.avaliacao.BoletimDetalhadoService.BoletimDetalhadoResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Boletim detalhado; no gateway, ALUNO e RESPONSAVEL só leem o do aluno ligado à conta. */
@RestController
@RequiredArgsConstructor
public class BoletimDetalhadoController {

    private final BoletimDetalhadoService service;

    @GetMapping("/api/alunos/{alunoId}/notas")
    public BoletimDetalhadoResponse notas(@PathVariable Long alunoId, @RequestParam Integer anoLetivo) {
        return service.gerar(alunoId, anoLetivo);
    }
}
