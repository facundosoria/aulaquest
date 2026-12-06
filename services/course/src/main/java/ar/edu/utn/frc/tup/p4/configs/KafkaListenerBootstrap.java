package ar.edu.utn.frc.tup.p4.configs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.stereotype.Component;

/**
 * Starts the Kafka listeners once the application is up, instead of letting
 * Spring start them during the refresh. A broker that does not resolve makes
 * the consumer constructor throw, and during the refresh that failure takes the
 * whole service down: no HTTP, no health, nothing. Courses has to keep serving
 * requests when the event bus is missing, so the failure is logged and the
 * listener simply stays down until somebody restarts it.
 */
@Component
public class KafkaListenerBootstrap {

    /** Records a listener that could not reach the broker. */
    private static final Logger LOG = LoggerFactory.getLogger(KafkaListenerBootstrap.class);

    /** Registry holding every declared Kafka listener container. */
    private final KafkaListenerEndpointRegistry registry;

    /** Tells whether listeners are meant to consume in this environment. */
    private final KafkaIntegrationProperties properties;

    /**
     * Creates the bootstrap.
     * @param endpointRegistry registry of Kafka listener containers
     * @param integrationProperties Kafka integration settings
     */
    public KafkaListenerBootstrap(KafkaListenerEndpointRegistry endpointRegistry,
                                  KafkaIntegrationProperties integrationProperties) {
        this.registry = endpointRegistry;
        this.properties = integrationProperties;
    }

    /** Starts every listener, tolerating a broker that is not there yet. */
    @EventListener(ApplicationReadyEvent.class)
    public void startListeners() {
        if (!properties.isListenerAutoStartup()) {
            LOG.info("Kafka listeners stay stopped: listener-auto-startup is false");
            return;
        }
        for (MessageListenerContainer container : registry.getListenerContainers()) {
            start(container);
        }
    }

    /**
     * Starts one container without letting its failure escape.
     * @param container listener container to start
     */
    private void start(MessageListenerContainer container) {
        try {
            container.start();
        } catch (RuntimeException exception) {
            LOG.error("Kafka listener {} did not start; the service keeps serving HTTP "
                            + "but consumes no events until it is restarted",
                    container.getListenerId(), exception);
        }
    }
}
