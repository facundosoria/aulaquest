package ar.edu.utn.frc.tup.p4.events.kafka;

import jakarta.annotation.PostConstruct;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Startup warning about a disabled platform event bus. With {@code
 * app.events.kafka.enabled=false} no producer template or dispatcher is
 * registered and every event of this service accumulates in the durable
 * outbox, so a deployment that forgets the flag silently stops telling Motor
 * about persisted content, finalized attempts and final corrections until the
 * bus is enabled. One WARN at startup surfaces that state without the log
 * spam a WARN per retained event would produce. Never fails the startup: a
 * disabled bus is a valid local/demo state.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class PlatformEventBusStartupCheck {

    /**
     * Value of {@code app.engine.sandbox.mode} that dispatches submissions
     * to the sandbox over Kafka.
     */
    private static final String KAFKA_MODE = "kafka";

    /**
     * Platform event bus configuration.
     */
    private final PlatformEventBusProperties properties;

    /**
     * Value of {@code app.engine.sandbox.mode}.
     */
    private final String sandboxMode;

    /**
     * Creates the startup check.
     * @param busProperties platform event bus configuration
     * @param mode the value of {@code app.engine.sandbox.mode}
     */
    public PlatformEventBusStartupCheck(PlatformEventBusProperties busProperties,
            @Value("${app.engine.sandbox.mode:local}") String mode) {
        this.properties = busProperties;
        this.sandboxMode = mode;
    }

    /**
     * Warns, once, when the platform event bus is disabled: without the flag
     * Motor never receives the events of this service. A second warning covers
     * the inconsistent combination with a Kafka sandbox dispatch.
     */
    @PostConstruct
    public void warnIfDisabled() {
        if (properties.isEnabled()) {
            return;
        }
        log.warn("Platform event bus is DISABLED (app.events.kafka.enabled=false / EVENTS_KAFKA_ENABLED): "
                + "PRACTICAL_CONTENT_PERSISTED, ATTEMPT_FINALIZED and CHALLENGE_CORRECTED accumulate in the "
                + "durable outbox and Motor receives nothing until it is enabled; enable it with "
                + "EVENTS_KAFKA_ENABLED=true");
        if (KAFKA_MODE.equals(sandboxMode)) {
            log.warn("app.engine.sandbox.mode=kafka but app.events.kafka.enabled=false: submissions are "
                    + "dispatched to the sandbox, but the events toward Motor wait in the durable outbox "
                    + "for an enabled platform producer");
        }
    }
}
