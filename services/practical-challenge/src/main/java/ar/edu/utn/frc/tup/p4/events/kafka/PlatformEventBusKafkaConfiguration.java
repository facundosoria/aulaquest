package ar.edu.utn.frc.tup.p4.events.kafka;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.util.HashMap;

/**
 * Kafka wiring of the way out, registered only when
 * {@code app.events.kafka.enabled=true} — independent from
 * {@code app.engine.sandbox.mode} (that one only picks the evaluation
 * strategy). When these beans are absent, every event stays in the durable
 * outbox until the bus is enabled.
 */
@Configuration
@SuppressWarnings("PMD.CommentSize")
@ConditionalOnProperty(prefix = "app.events.kafka", name = "enabled", havingValue = "true")
public class PlatformEventBusKafkaConfiguration {

    /**
     * Name of the template bean, distinct from the sandbox dead letter
     * template registered by {@code SandboxKafkaConfiguration}: both are a
     * {@code KafkaTemplate}, so the outbox dispatcher asks for this one by
     * name.
     */
    public static final String TEMPLATE_BEAN_NAME = "platformEventBusTemplate";

    /** Producer factory owned by the Spring context and closed with it. */
    public static final String PRODUCER_FACTORY_BEAN_NAME = "platformEventBusProducerFactory";

    /** Scheduler isolated from attempt deadlines and sandbox reconciliation. */
    public static final String PLATFORM_EVENT_OUTBOX_SCHEDULER = "platformEventOutboxScheduler";

    /**
     * Producer factory for the platform bus. It remains a Spring bean so its producer
     * connections close with the application context.
     * @param kafkaProperties the Spring Kafka properties (bootstrap servers)
     * @param busProperties bound on synchronous metadata and buffer waits
     * @return producer factory configured for plain JSON text
     */
    @Bean(value = PRODUCER_FACTORY_BEAN_NAME, defaultCandidate = false)
    public DefaultKafkaProducerFactory<String, String> platformEventBusProducerFactory(
            KafkaProperties kafkaProperties,
            PlatformEventBusProperties busProperties) {
        var producerProperties = new HashMap<>(kafkaProperties.buildProducerProperties());
        producerProperties.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, busProperties.getSendTimeoutMs());
        return new DefaultKafkaProducerFactory<>(producerProperties, new StringSerializer(), new StringSerializer());
    }

    /**
     * Template used to publish persisted platform events.
     * @param producerFactory the context-managed platform event producer factory
     * @return template for publishing platform events
     */
    @Bean(TEMPLATE_BEAN_NAME)
    public KafkaTemplate<String, String> platformEventBusTemplate(
            @Qualifier(PRODUCER_FACTORY_BEAN_NAME)
            DefaultKafkaProducerFactory<String, String> producerFactory) {
        return new KafkaTemplate<>(producerFactory);
    }

    /**
     * Keeps broker outages from delaying deadline freezes and the sandbox sweeper.
     * @return dedicated single-thread scheduler, managed by Spring
     */
    @Bean(value = PLATFORM_EVENT_OUTBOX_SCHEDULER, defaultCandidate = false)
    public ThreadPoolTaskScheduler platformEventOutboxScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("platform-event-outbox-");
        return scheduler;
    }
}
