package com.utn.tpi.roadmap.config;

import com.utn.tpi.roadmap.Application;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Prueba que el perfil prod no arranca sin variables de entorno configuradas (#219).
 */
class ProdProfileFailFastTest {

    @Test
    void prodProfileWithoutRequiredEnvironmentFailsFast() {
        assertThatThrownBy(() -> new SpringApplicationBuilder(Application.class)
                .profiles("prod")
                .run())
                .isNotNull();
    }
}
