package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.impl.MockBankBalances;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankDeactivationSimulator;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Context-level coverage of the gates of {@link DevMockBankController}: the explicit {@code dev}
 * profile (US-9727 T03) and the {@code transport=mock} of {@link MockBankBalances}. Outside that
 * combination the routes are not registered and answer 404.
 */
class DevMockBankControllerConditionalTest {

    private static final String DEV = "spring.profiles.active=dev";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(MockBankBalances.class, DevMockBankController.class, PropertiesConfig.class);

    @Test
    @DisplayName("dev + transport=mock yields the DevMockBankController bean")
    void contextLoads_shouldCreateController_whenDevAndTransportIsMock() {
        contextRunner.withPropertyValues(DEV, "market.messaging.transport=mock")
                .run(context -> assertThat(context).hasSingleBean(DevMockBankController.class));
    }

    @Test
    @DisplayName("dev with an omitted transport still yields the bean, per matchIfMissing=true")
    void contextLoads_shouldCreateController_whenDevAndTransportIsOmitted() {
        contextRunner.withPropertyValues(DEV)
                .run(context -> assertThat(context).hasSingleBean(DevMockBankController.class));
    }

    @Test
    @DisplayName("dev + transport=kafka yields no DevMockBankController bean")
    void contextLoads_shouldNotCreateController_whenTransportIsKafka() {
        contextRunner.withPropertyValues(DEV, "market.messaging.transport=kafka")
                .run(context -> assertThat(context).doesNotHaveBean(DevMockBankController.class));
    }

    @Test
    @DisplayName("prod yields no DevMockBankController bean even with transport=mock")
    void contextLoads_shouldNotCreateController_whenProfileIsProd() {
        contextRunner.withPropertyValues("spring.profiles.active=prod", "market.messaging.transport=mock")
                .run(context -> assertThat(context).doesNotHaveBean(DevMockBankController.class));
    }

    @Test
    @DisplayName("no profile yields no DevMockBankController bean even with transport=mock")
    void contextLoads_shouldNotCreateController_whenNoProfileIsActive() {
        contextRunner.withPropertyValues("market.messaging.transport=mock")
                .run(context -> assertThat(context).doesNotHaveBean(DevMockBankController.class));
    }

    /**
     * Supplies the {@link MessagingProperties} that {@link MockBankBalances} requires, and a
     * stand-in {@link MockBankDeactivationSimulator} for the controller (US-9472 T06).
     */
    @Configuration
    static class PropertiesConfig {

        @Bean
        MessagingProperties messagingProperties() {
            return new MessagingProperties();
        }

        @Bean
        MockBankDeactivationSimulator mockBankDeactivationSimulator() {
            return mock(MockBankDeactivationSimulator.class);
        }
    }
}
