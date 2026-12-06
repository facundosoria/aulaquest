package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldKafkaListener;
import ar.edu.utn.frc.tup.p4.listeners.CoursesEventsKafkaListener;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Wiring of the Kafka listener container factories (S4) on the real Spring Boot Kafka auto-configuration: the shared
 * {@link CommonErrorHandler} must stay the only one (Boot applies it through
 * {@code getIfUnique()}, so a second bean would silently strip the shared
 * handler and the DLT from {@code courses.events}), the dedicated
 * {@code accounting.events} factory differs only in its error handler, and
 * its backoff switch falls back to the shared handler.
 */
@DisplayName("Kafka listener container factories wiring")
class KafkaConfigWiringTest {

    private static final String DEDICATED = "accountingEventsListenerContainerFactory";
    private static final String DEFAULT = "kafkaListenerContainerFactory";

    /** A registry for the dead-letter metrics, which the context does not provide by itself. */
    @Configuration
    static class MetricsConfig {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(KafkaAutoConfiguration.class))
                .withUserConfiguration(MetricsConfig.class, MessagingProperties.class, KafkaDeadLetterMetrics.class,
                        KafkaConfig.class)
                .withPropertyValues("market.messaging.transport=kafka",
                        "spring.kafka.bootstrap-servers=localhost:9092",
                        "spring.kafka.listener.ack-mode=manual_immediate",
                        "spring.kafka.listener.observation-enabled=true");
    }

    private static ConcurrentMessageListenerContainer<Object, Object> container(
            AssertableApplicationContext context, String factoryBean) {
        @SuppressWarnings("unchecked")
        ConcurrentKafkaListenerContainerFactory<Object, Object> factory =
                context.getBean(factoryBean, ConcurrentKafkaListenerContainerFactory.class);
        return factory.createContainer("accounting.events");
    }

    @Test
    @DisplayName("exactly one CommonErrorHandler bean: the dedicated handler is built privately, not registered")
    void context_shouldHaveASingleCommonErrorHandler() {
        runner().run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBeansOfType(CommonErrorHandler.class)).hasSize(1);
            assertThat(context).hasBean("kafkaListenerErrorHandler");
        });
    }

    @Test
    @DisplayName("default factory keeps the shared handler, the dedicated factory has its own DefaultErrorHandler")
    void dedicatedFactory_shouldDifferFromTheDefaultOneOnlyInItsErrorHandler_whenOn() {
        runner().run(context -> {
            CommonErrorHandler shared = context.getBean(CommonErrorHandler.class);

            ConcurrentMessageListenerContainer<Object, Object> byDefault = container(context, DEFAULT);
            ConcurrentMessageListenerContainer<Object, Object> dedicated = container(context, DEDICATED);

            assertThat(context.getBean(DEFAULT)).isNotSameAs(context.getBean(DEDICATED));
            assertThat(byDefault.getCommonErrorHandler()).isSameAs(shared);
            assertThat(dedicated.getCommonErrorHandler()).isInstanceOf(DefaultErrorHandler.class)
                    .isNotSameAs(shared);
        });
    }

    @Test
    @DisplayName("parity: the dedicated factory has the ack mode and the observation setting of the shared one")
    void dedicatedFactory_shouldKeepTheAckModeAndObservationOfTheSharedFactory() {
        runner().run(context -> {
            ContainerProperties byDefault = container(context, DEFAULT).getContainerProperties();
            ContainerProperties dedicated = container(context, DEDICATED).getContainerProperties();

            assertThat(byDefault.getAckMode()).isEqualTo(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
            assertThat(dedicated.getAckMode()).isEqualTo(byDefault.getAckMode());
            assertThat(byDefault.isObservationEnabled()).isTrue();
            assertThat(dedicated.isObservationEnabled()).isEqualTo(byDefault.isObservationEnabled());
        });
    }

    @Test
    @DisplayName("switch off: the dedicated factory uses the shared handler")
    void dedicatedFactory_shouldUseTheSharedHandler_whenTheBackoffIsOff() {
        runner().withPropertyValues("market.messaging.accounting-events-retry.enabled=false").run(context -> {
            CommonErrorHandler shared = context.getBean(CommonErrorHandler.class);

            assertThat(container(context, DEDICATED).getCommonErrorHandler()).isSameAs(shared);
            assertThat(context.getBeansOfType(CommonErrorHandler.class)).hasSize(1);
        });
    }

    @Test
    @DisplayName("listeners: accounting.events names the dedicated factory, courses.events keeps the default one")
    void listeners_shouldPickTheirFactory() throws NoSuchMethodException {
        KafkaListener accounting = AccountingHoldKafkaListener.class
                .getMethod("onMessage", String.class, byte[].class).getAnnotation(KafkaListener.class);
        KafkaListener courses = java.util.Arrays.stream(CoursesEventsKafkaListener.class.getDeclaredMethods())
                .map(method -> method.getAnnotation(KafkaListener.class)).filter(java.util.Objects::nonNull)
                .findFirst().orElseThrow();

        assertThat(accounting.containerFactory()).isEqualTo(DEDICATED);
        assertThat(courses.containerFactory()).as("blank means Boot's default factory").isEmpty();
    }
}
