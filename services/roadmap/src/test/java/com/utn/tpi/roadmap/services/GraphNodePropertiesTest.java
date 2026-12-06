package com.utn.tpi.roadmap.services;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binding del tope externo de reintentos por nodo ({@code app.graph.node}).
 */
class GraphNodePropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class);

    @EnableConfigurationProperties(GraphNodeProperties.class)
    static class Config {
    }

    @Test
    @DisplayName("sin NODE_MAX_RETRIES el tope queda null, sin valores inventados")
    void leaves_cap_null_when_absent() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(GraphNodeProperties.class))
                    .isEqualTo(new GraphNodeProperties(null));
        });
    }

    @Test
    @DisplayName("bindean el tope cuando está configurado")
    void binds_cap_when_present() {
        runner.withPropertyValues("app.graph.node.max-retries=5")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(GraphNodeProperties.class))
                            .isEqualTo(new GraphNodeProperties(5));
                });
    }

    @Test
    @DisplayName("rechaza un tope negativo al arrancar")
    void refuses_negative_cap() {
        runner.withPropertyValues("app.graph.node.max-retries=-1")
                .run(context -> assertThat(context).hasFailed());
    }
}
