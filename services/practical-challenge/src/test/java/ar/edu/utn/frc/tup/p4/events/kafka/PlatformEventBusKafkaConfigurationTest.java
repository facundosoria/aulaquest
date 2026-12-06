package ar.edu.utn.frc.tup.p4.events.kafka;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PlatformEventBusKafkaConfigurationTest {

    private final PlatformEventBusKafkaConfiguration configuration = new PlatformEventBusKafkaConfiguration();

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(KafkaAutoConfiguration.class, TaskSchedulingAutoConfiguration.class))
            .withUserConfiguration(PlatformEventBusKafkaConfiguration.class, PlatformEventBusProperties.class,
                    SchedulingConfiguration.class);

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class SchedulingConfiguration {
    }

    @Test
    void reportsTheTema05ProducerNameBackofficeAndTheMotorFilterOn() {
        assertThat(new PlatformEventBusProperties().getProducer()).isEqualTo("tema-05-practical-challenge-service");
    }

    @Test
    void buildsAProducerTemplateFromTheSpringKafkaProperties() {
        KafkaProperties kafkaProperties = new KafkaProperties();
        kafkaProperties.setBootstrapServers(List.of("event-bus:29092"));

        PlatformEventBusProperties properties = new PlatformEventBusProperties();
        properties.setSendTimeoutMs(120);
        var factory = configuration.platformEventBusProducerFactory(kafkaProperties, properties);
        KafkaTemplate<String, String> template = configuration.platformEventBusTemplate(factory);

        assertThat(template).isNotNull();
        assertThat(template.getDefaultTopic()).isNull();
        assertThat(factory.getConfigurationProperties()).containsEntry("max.block.ms", 120L);
    }

    @Test
    void registersTheProducerBeanOnlyWhenTheEventBusIsEnabled() {
        contextRunner.withPropertyValues("app.events.kafka.enabled=true")
                .run(context -> assertThat(context).hasBean(PlatformEventBusKafkaConfiguration.TEMPLATE_BEAN_NAME)
                        .hasBean(PlatformEventBusKafkaConfiguration.PRODUCER_FACTORY_BEAN_NAME)
                        .hasBean(PlatformEventBusKafkaConfiguration.PLATFORM_EVENT_OUTBOX_SCHEDULER));
    }

    @Test
    void doesNotRegisterTheProducerBeanWhenTheEventBusIsDisabled() {
        contextRunner.run(context -> assertThat(context).doesNotHaveBean(
                PlatformEventBusKafkaConfiguration.TEMPLATE_BEAN_NAME));
    }

    @Test
    void outboxDeliveryDoesNotReplaceTheSchedulerOfDeadlineAndRecoveryJobs() {
        contextRunner.withPropertyValues("app.events.kafka.enabled=true").run(context -> {
            assertThat(context).hasBean("taskScheduler");
            assertThat(context.getBean(PlatformEventBusKafkaConfiguration.PLATFORM_EVENT_OUTBOX_SCHEDULER))
                    .isNotSameAs(context.getBean("taskScheduler"));
        });
    }

    @Test
    void doesNotRegisterTheProducerBeanJustBecauseTheSandboxModeIsKafka() {
        // The old coupling: this property alone must no longer be enough.
        contextRunner.withPropertyValues("app.engine.sandbox.mode=kafka")
                .run(context -> assertThat(context).doesNotHaveBean(
                        PlatformEventBusKafkaConfiguration.TEMPLATE_BEAN_NAME));
    }
}
