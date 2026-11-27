package com.distrischool.gestao_administrativa.common;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * Relógio injetável, no fuso da escola: define o ano letivo padrão das consultas da grade e os
 * testes o fixam.
 */
@Configuration
public class RelogioConfig {

    public static final ZoneId FUSO_ESCOLA = ZoneId.of("America/Sao_Paulo");

    @Bean
    Clock clock() {
        return Clock.system(FUSO_ESCOLA);
    }
}
