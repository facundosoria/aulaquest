package ar.edu.utn.frc.tup.p4.parameters;

import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.events.kafka.ParameterCatalogDeclaredPayload;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Declares the parameter catalog to the Backoffice on every startup. The list lives in code, so a change in it
 * always comes with a deployment and therefore with a new snapshot. The event goes through the durable outbox:
 * an unavailable broker delays it, and a failure to enqueue it never blocks the startup.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.events.kafka", name = "enabled", havingValue = "true")
@SuppressWarnings("PMD.CommentSize")
public class ParameterCatalogPublisher {

    /** The parameters and their factory defaults. */
    private final ParameterCatalog catalog;

    /** Platform event bus publisher (outbox). */
    private final EventPublisher eventPublisher;

    /** Publishes the full snapshot once the application is ready. */
    @EventListener(ApplicationReadyEvent.class)
    public void publishOnStartup() {
        try {
            eventPublisher.publishParameterCatalogDeclared(new ParameterCatalogDeclaredPayload(
                    ParameterCatalog.OWNER_MICROSERVICE, ParameterCatalog.CATALOG_VERSION,
                    catalog.toDeclaredParameters()));
        } catch (RuntimeException failure) {
            log.warn("The parameter catalog could not be queued; it is declared again on the next startup", failure);
        }
    }
}
