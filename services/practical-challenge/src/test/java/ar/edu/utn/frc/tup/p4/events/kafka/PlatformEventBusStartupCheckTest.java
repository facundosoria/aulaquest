package ar.edu.utn.frc.tup.p4.events.kafka;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The disabled bus must be visible at startup, once, without failing it.
 */
class PlatformEventBusStartupCheckTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(PlatformEventBusStartupCheck.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void attachAppender() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(appender);
    }

    private List<String> warnings() {
        return appender.list.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    @Test
    void warnsOnceWhenTheBusIsDisabled() {
        PlatformEventBusProperties properties = new PlatformEventBusProperties();

        new PlatformEventBusStartupCheck(properties, "local").warnIfDisabled();

        List<String> captured = warnings();
        assertThat(captured).hasSize(1);
        assertThat(captured.get(0)).contains("EVENTS_KAFKA_ENABLED").contains("Motor")
                .contains("PRACTICAL_CONTENT_PERSISTED").contains("ATTEMPT_FINALIZED")
                .contains("CHALLENGE_CORRECTED");
    }

    @Test
    void staysSilentWhenTheBusIsEnabled() {
        PlatformEventBusProperties properties = new PlatformEventBusProperties();
        properties.setEnabled(true);

        new PlatformEventBusStartupCheck(properties, "local").warnIfDisabled();

        assertThat(warnings()).isEmpty();
    }

    @Test
    void addsTheSandboxMismatchWarningWhenSubmissionsGoOverKafka() {
        PlatformEventBusProperties properties = new PlatformEventBusProperties();

        new PlatformEventBusStartupCheck(properties, "kafka").warnIfDisabled();

        List<String> captured = warnings();
        assertThat(captured).hasSize(2);
        assertThat(captured).anySatisfy(message -> assertThat(message)
                .contains("app.engine.sandbox.mode=kafka").contains("app.events.kafka.enabled=false"));
    }

    @Test
    void doesNotAddTheSandboxMismatchWarningInLocalMode() {
        PlatformEventBusProperties properties = new PlatformEventBusProperties();

        new PlatformEventBusStartupCheck(properties, "local").warnIfDisabled();

        List<String> captured = warnings();
        assertThat(captured).hasSize(1);
        assertThat(captured.get(0)).doesNotContain("sandbox.mode=kafka");
    }
}
