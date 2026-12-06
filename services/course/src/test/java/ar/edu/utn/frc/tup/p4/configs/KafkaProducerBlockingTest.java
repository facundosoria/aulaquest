package ar.edu.utn.frc.tup.p4.configs;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.ProducerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards the timeout that keeps a dead broker from hanging a request. */
class KafkaProducerBlockingTest {

    /** Default that Kafka applies when nobody sets max.block.ms. */
    private static final int KAFKA_DEFAULT_MAX_BLOCK_MS = 60_000;

    private DefaultKafkaProducerFactory<String, String> factoryWith(int maxBlockMs) {
        KafkaIntegrationProperties properties = new KafkaIntegrationProperties();
        properties.setMaxBlockMs(maxBlockMs);
        ProducerFactory<String, String> factory =
                new KafkaConfig().kafkaProducerFactory(properties);
        return (DefaultKafkaProducerFactory<String, String>) factory;
    }

    @Test
    void boundsHowLongSendMayBlockOnAnUnreachableBroker() {
        Object configured = factoryWith(2000)
                .getConfigurationProperties()
                .get(ProducerConfig.MAX_BLOCK_MS_CONFIG);

        assertEquals(2000, configured);
        assertTrue((int) configured < KAFKA_DEFAULT_MAX_BLOCK_MS,
                "max.block.ms must stay under the Kafka default, or a dead broker "
                        + "blocks the request thread until the gateway gives up");
    }

    @Test
    void keepsTheValueConfigurablePerEnvironment() {
        assertEquals(500, factoryWith(500)
                .getConfigurationProperties()
                .get(ProducerConfig.MAX_BLOCK_MS_CONFIG));
    }

    @Test
    void defaultsToATimeoutShorterThanTheGatewayPatience() {
        assertEquals(2000, new KafkaIntegrationProperties().getMaxBlockMs());
    }

    @Test
    void configuresAnIdempotentProducerForOutboxRedelivery() {
        var config = factoryWith(2000).getConfigurationProperties();

        assertEquals(true, config.get(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG));
        assertEquals("all", config.get(ProducerConfig.ACKS_CONFIG));
    }
}
