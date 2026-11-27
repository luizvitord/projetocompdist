package com.distrischool.usuarios.senha;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A senha segue as mesmas regras do cadastro de usuário (6 a 72 caracteres, o limite do BCrypt). */
public record RedefinicaoSenhaRequest(
        @NotBlank @Size(max = 128) String token,
        @NotBlank @Size(min = 6, max = 72) String senha
) {
}
