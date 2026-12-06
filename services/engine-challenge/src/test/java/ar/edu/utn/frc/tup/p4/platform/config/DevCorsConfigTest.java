package ar.edu.utn.frc.tup.p4.platform.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.cors.CorsConfigurationSource;

/**
 * G09-HU11 demo scaffolding conditions (FOLLOW-UP: demo-only, delete with
 * {@code DevCorsConfig} once the Gateway resolves CORS centrally instead of
 * the demo calling this service directly).
 *
 * <p>The CORS source exists only when {@code app.cors.allowed-origins} is
 * set (development profile). This test checks the bean conditions without
 * Testcontainers or a database.
 */
class DevCorsConfigTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(DevCorsConfig.class)
            .withPropertyValues("spring.profiles.active=dev");

    @Test
    void ignoresDemoOriginsOutsideDev() {
        contextRunner.withPropertyValues("spring.profiles.active=prod", "app.cors.allowed-origins=http://localhost:3000")
                .run(context -> assertThat(context).doesNotHaveBean(CorsConfigurationSource.class));
    }

    @Test
    void corsSourceIsAbsentWhenThePropertyIsMissing() {
        contextRunner.run(context -> {
            assertThat(context).doesNotHaveBean(CorsConfigurationSource.class);
        });
    }

    @Test
    void corsSourceIsPresentWhenThePropertyIsSet() {
        contextRunner
                .withPropertyValues("app.cors.allowed-origins=http://localhost:8899")
                .run(context -> {
                    assertThat(context).hasSingleBean(CorsConfigurationSource.class);
                });
    }
}
