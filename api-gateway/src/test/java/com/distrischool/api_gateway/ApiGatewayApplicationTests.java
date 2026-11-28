package com.distrischool.api_gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = {
        "ADMINISTRATIVA_URL=http://administrativa.test",
        "ESCOLAR_URL=http://escolar.test",
        "USUARIOS_URL=http://usuarios.test",
        "NOTIFICACAO_URL=http://notificacao.test"
})
class ApiGatewayApplicationTests {

    @DynamicPropertySource
    static void segredoDoTeste(DynamicPropertyRegistry registry) {
        registry.add("JWT_SECRET", () -> java.util.UUID.randomUUID().toString());
    }

    @Test
    void contextLoads() {
    }
}
