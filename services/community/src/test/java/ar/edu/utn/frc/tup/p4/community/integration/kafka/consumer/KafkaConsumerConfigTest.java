package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.mock.env.MockEnvironment;

class KafkaConsumerConfigTest {

    private static final String BROKER = "broker:9092";

    private final KafkaConsumerConfig config = new KafkaConsumerConfig();

    @Test
    void appliesTheConfiguredBackoffs() {
        final ConsumerFactory<String, String> factory = config.consumerFactory(BROKER, 500L, 5000L);

        final Map<String, Object> props = factory.getConfigurationProperties();

        assertThat(props)
                .containsEntry(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, BROKER)
                .containsEntry(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class)
                .containsEntry(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class)
                .containsEntry(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest")
                .containsEntry(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false)
                .containsEntry(ConsumerConfig.RECONNECT_BACKOFF_MS_CONFIG, 500L)
                .containsEntry(ConsumerConfig.RECONNECT_BACKOFF_MAX_MS_CONFIG, 5000L);
    }

    @Test
    void shippedDefaultsMatchKafkaClientDefaults() throws IOException {
        final MockEnvironment env = applicationProperties();

        final ConsumerFactory<String, String> factory = config.consumerFactory(
                BROKER,
                env.getRequiredProperty("app.kafka.consumer.reconnect-backoff-ms", Long.class),
                env.getRequiredProperty("app.kafka.consumer.reconnect-backoff-max-ms", Long.class));

        final Map<String, Object> props = factory.getConfigurationProperties();
        assertThat(props)
                .containsEntry(ConsumerConfig.RECONNECT_BACKOFF_MS_CONFIG, 50L)
                .containsEntry(ConsumerConfig.RECONNECT_BACKOFF_MAX_MS_CONFIG, 1000L);
        assertThat((Long) props.get(ConsumerConfig.RECONNECT_BACKOFF_MAX_MS_CONFIG))
                .isGreaterThanOrEqualTo((Long) props.get(ConsumerConfig.RECONNECT_BACKOFF_MS_CONFIG));
    }

    @Test
    void devIncreasesReconnectBackoffWhenBrokerIsMissing() throws IOException {
        final MockEnvironment env = applicationProperties();
        env.getPropertySources().addFirst(new ResourcePropertySource("classpath:application-dev.properties"));

        final ConsumerFactory<String, String> factory = config.consumerFactory(
                BROKER,
                env.getRequiredProperty("app.kafka.consumer.reconnect-backoff-ms", Long.class),
                env.getRequiredProperty("app.kafka.consumer.reconnect-backoff-max-ms", Long.class));

        final Map<String, Object> props = factory.getConfigurationProperties();
        assertThat(props)
                .containsEntry(ConsumerConfig.RECONNECT_BACKOFF_MS_CONFIG, 10000L)
                .containsEntry(ConsumerConfig.RECONNECT_BACKOFF_MAX_MS_CONFIG, 60000L);
    }

    private static MockEnvironment applicationProperties() throws IOException {
        final MockEnvironment env = new MockEnvironment();
        env.getPropertySources().addLast(new ResourcePropertySource("classpath:application.properties"));
        return env;
    }
}
