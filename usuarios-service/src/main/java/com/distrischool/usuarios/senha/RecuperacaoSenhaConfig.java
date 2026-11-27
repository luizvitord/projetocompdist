package com.distrischool.usuarios.senha;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(RedefinicaoSenhaProperties.class)
public class RecuperacaoSenhaConfig {
}
