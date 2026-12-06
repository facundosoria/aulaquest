package ar.edu.utn.frc.tup.p4.community.integration.kafka.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Map;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.junit.jupiter.api.Test;

import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.env.MockPropertySource;

class KafkaProducerConfigTest {

    private static final String BROKER = "broker:9092";

    private final KafkaProducerConfig config = new KafkaProducerConfig();

    @Test
    void appliesTheConfiguredTimeouts() {
        final ProducerFactory<String, String> factory = config.producerFactory(BROKER, 1_000, 2_000, 4_000);

        final Map<String, Object> props = factory.getConfigurationProperties();

        assertThat(props)
                .containsEntry(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, BROKER)
                .containsEntry(ProducerConfig.MAX_BLOCK_MS_CONFIG, 1_000)
                .containsEntry(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 2_000)
                .containsEntry(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 4_000);
    }

    @Test
    void shippedDefaultsKeepDeliveryTimeoutAboveRequestTimeout() throws IOException {
        final MockEnvironment env = applicationProperties();

        final ProducerFactory<String, String> factory = config.producerFactory(BROKER,
                env.getRequiredProperty("app.kafka.producer.max-block-ms", Integer.class),
                env.getRequiredProperty("app.kafka.producer.request-timeout-ms", Integer.class),
                env.getRequiredProperty("app.kafka.producer.delivery-timeout-ms", Integer.class));

        final Map<String, Object> props = factory.getConfigurationProperties();
        assertThat(props)
                .containsEntry(ProducerConfig.MAX_BLOCK_MS_CONFIG, 5_000)
                .containsEntry(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 5_000)
                .containsEntry(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 10_000);
        assertThat((Integer) props.get(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG))
                .isGreaterThanOrEqualTo((Integer) props.get(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG));
    }

    @Test
    void mapsKafkaServersToTheBootstrapProperty() throws IOException {
        final MockEnvironment env = applicationProperties();
        env.getPropertySources().addFirst(new MockPropertySource("env").withProperty("KAFKA_SERVERS", "kafka:9092"));

        assertThat(env.getProperty("spring.kafka.bootstrap-servers")).isEqualTo("kafka:9092");
    }

    @Test
    void devFallsBackToTheLocalBrokerWhenKafkaServersIsMissing() throws IOException {
        final MockEnvironment env = applicationProperties();
        env.getPropertySources().addFirst(new ResourcePropertySource("classpath:application-dev.properties"));

        assertThat(env.getProperty("spring.kafka.bootstrap-servers")).isEqualTo("localhost:9094");
    }

    @Test
    void baseHasNoBrokerDefaultSoProdMustProvideOne() throws IOException {
        assertThat(applicationProperties().getProperty("spring.kafka.bootstrap-servers")).isEmpty();
    }

    private static MockEnvironment applicationProperties() throws IOException {
        final MockEnvironment env = new MockEnvironment();
        env.getPropertySources().addLast(new ResourcePropertySource("classpath:application.properties"));
        return env;
    }
}
