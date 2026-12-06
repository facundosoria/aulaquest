package com.utn.tpi.roadmap.services;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binding de los defaults locales de parámetros de desafío ({@code app.challenge.defaults}).
 */
class ChallengeDefaultsPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class);

    @EnableConfigurationProperties(ChallengeDefaultsProperties.class)
    static class Config {
    }

    @Test
    @DisplayName("bindean los defaults cuando están configurados")
    void binds_values_when_present() {
        runner.withPropertyValues(
                        "app.challenge.defaults.allowed-retries=3",
                        "app.challenge.defaults.time-limit-minutes=45")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(ChallengeDefaultsProperties.class))
                            .isEqualTo(new ChallengeDefaultsProperties(3, 45));
                });
    }

    @Test
    @DisplayName("sin propiedades los defaults quedan null, sin valores inventados")
    void leaves_defaults_null_when_absent() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(ChallengeDefaultsProperties.class))
                    .isEqualTo(new ChallengeDefaultsProperties(null, null));
        });
    }

    @Test
    @DisplayName("rechaza intentos negativos en vez de publicarlos al Motor")
    void refuses_negative_allowed_retries() {
        runner.withPropertyValues("app.challenge.defaults.allowed-retries=-1")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("acepta un tiempo límite de cero minutos")
    void accepts_zero_time_limit() {
        runner.withPropertyValues("app.challenge.defaults.time-limit-minutes=0")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(ChallengeDefaultsProperties.class).timeLimitMinutes()).isZero();
                });
    }

    @Test
    @DisplayName("variable de entorno vacía = sin default (null)")
    void leaves_defaults_null_when_env_placeholders_are_empty() {
        runner.withPropertyValues(
                        "app.challenge.defaults.xp-base=",
                        "app.challenge.defaults.allowed-retries=",
                        "app.challenge.defaults.time-limit-minutes=")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(ChallengeDefaultsProperties.class))
                            .isEqualTo(new ChallengeDefaultsProperties(null, null));
                });
    }
}
