package ar.edu.utn.frc.tup.p4.platform.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

class ProductionRuntimeConfigurationValidatorTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(ValidatorConfiguration.class)
            .withPropertyValues(
                    "spring.profiles.active=prod",
                    "app.client-secret=",
                    "app.correction.callback-secret=",
                    "eureka.client.enabled=true",
                    "eureka.client.service-url.defaultZone=",
                    "spring.datasource.url=",
                    "spring.datasource.username=",
                    "spring.datasource.password=");

    @Test
    void productionContextFailsWhenRequiredSettingsAreEmpty() {
        contextRunner.run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure())
                    .hasRootCauseMessage("Missing required production configuration: "
                            + "APP_CLIENT_SECRET, APP_CORRECTION_CALLBACK_SECRET, "
                            + "EUREKA_URL (when Eureka is enabled), "
                            + "SPRING_DATASOURCE_URL or DB_URL, "
                            + "SPRING_DATASOURCE_USERNAME or DB_USER, "
                            + "SPRING_DATASOURCE_PASSWORD or DB_PASSWORD");
        });
    }

    @Test
    void productionContextStartsWhenRequiredSettingsArePresent() {
        contextRunner
                .withPropertyValues(
                        "app.client-secret=identity-secret",
                        "app.correction.callback-secret=callback-secret",
                        "eureka.client.service-url.defaultZone=http://eureka:8761/eureka/",
                        "spring.datasource.url=jdbc:postgresql://database:5432/challenge",
                        "spring.datasource.username=challenge",
                        "spring.datasource.password=database-secret")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void productionRejectsEnabledStubsEvenWithDevProfile() {
        contextRunner.withPropertyValues("spring.profiles.active=prod,dev", "challenge.stubs.enabled=true")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasRootCauseMessage(
                            "Development stubs cannot be enabled in production");
                });
    }

    @Configuration(proxyBeanMethods = false)
    @Import(ProductionRuntimeConfigurationValidator.class)
    static class ValidatorConfiguration {
    }
}
