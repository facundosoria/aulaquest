package ar.edu.utn.frc.tup.p4.events;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Avisa al arrancar si el publicador o el consumidor de eventos estan apagados (issue #67).
 *
 * <p>Los flags vienen en {@code false} por defecto para poder correr sin broker (local, tests).
 * El costo es que, en un entorno con broker donde nadie los enciende, el motor no recibe
 * {@code ATTEMPT_FINALIZED} ni {@code CHALLENGE_CORRECTED} y no hay ningun error visible: los
 * eventos quedan {@code PENDING} en el outbox. El aviso deja esa pista en el log.</p>
 */
@Slf4j
@Component
public class EventsDisabledNotice {

    /** Si el publicador del outbox esta encendido. */
    private final boolean publisherEnabled;

    /** Si el consumidor de vencimientos esta encendido. */
    private final boolean consumerEnabled;

    /**
     * Crea el aviso con el valor de los dos flags.
     *
     * @param publisher valor de {@code app.events.publisher.enabled}
     * @param consumer  valor de {@code app.events.consumer.enabled}
     */
    public EventsDisabledNotice(@Value("${app.events.publisher.enabled:false}") final boolean publisher,
                                @Value("${app.events.consumer.enabled:false}") final boolean consumer) {
        this.publisherEnabled = publisher;
        this.consumerEnabled = consumer;
    }

    /** Loguea un WARN por cada flag apagado, cuando la aplicacion ya esta lista. */
    @EventListener(ApplicationReadyEvent.class)
    public void warnIfDisabled() {
        if (!publisherEnabled) {
            log.warn("[eventos] Publicador apagado (APP_EVENTS_PUBLISHER_ENABLED=false): los eventos quedan "
                    + "PENDING en outbox_event y el motor no los recibe. Con broker, encenderlo.");
        }
        if (!consumerEnabled) {
            log.warn("[eventos] Consumidor apagado (APP_EVENTS_CONSUMER_ENABLED=false): no se procesan "
                    + "ATTEMPT_EXPIRED ni CHALLENGE_ABORTED del motor. Con broker, encenderlo.");
        }
    }
}
