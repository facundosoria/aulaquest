package ar.edu.utn.frc.tup.p4.llm.outbox;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LlmOutboxHeldMonitorTest {

    private static final Instant NOW = Instant.parse("2026-11-05T12:00:00Z");
    private static final String HELD_BACKLOG = "HELD ATTEMPT_CLOSED events";

    @Mock
    private LlmOutboxRepository repository;

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final MutableClock clock = new MutableClock(NOW);
    private final Logger logger = (Logger) LoggerFactory.getLogger(LlmOutboxHeldMonitor.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    private LlmOutboxHeldMonitor monitor;

    @BeforeEach
    void attachesTheLogAppender() {
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.WARN);
        monitor = new LlmOutboxHeldMonitor(repository, provider(meters), clock, false);
    }

    @AfterEach
    void detachesTheLogAppender() {
        logger.detachAppender(appender);
        logger.setLevel(null);
    }

    @Test
    void theGaugeReflectsTheHeldCountOfEveryReason() {
        givenRows(rows(row("NO_USABLE_EVIDENCE", 14L), row("INVALID_SNAPSHOT", 3L), row(null, 1L)), rows());

        monitor.refresh();

        assertThat(gauge("NO_USABLE_EVIDENCE")).isEqualTo(14.0);
        assertThat(gauge("INVALID_SNAPSHOT")).isEqualTo(3.0);
        assertThat(gauge("UNKNOWN")).isEqualTo(1.0);
        assertThat(warnings()).isEmpty();
    }

    @Test
    void aReasonThatDisappearsDropsItsGaugeToZero() {
        when(repository.countByStatusGroupedByLastError(LlmOutboxStatus.HELD))
                .thenReturn(rows(row("NO_USABLE_EVIDENCE", 14L)), rows());
        when(repository.countByStatusCreatedBeforeGroupedByLastError(
                eq(LlmOutboxStatus.HELD), any(Instant.class))).thenReturn(rows());

        monitor.refresh();
        monitor.refresh();

        assertThat(gauge("NO_USABLE_EVIDENCE")).isZero();
    }

    @Test
    void warnsOncePerWindowWithTheCountsAndTheFlagValue() {
        givenRows(rows(row("NO_USABLE_EVIDENCE", 14L)),
                rows(row("NO_USABLE_EVIDENCE", 9L), row("INVALID_SNAPSHOT", 2L)));

        monitor.refresh();
        monitor.refresh();

        assertThat(warnings()).hasSize(1);
        assertThat(warnings().get(0))
                .contains(HELD_BACKLOG)
                .contains("older than 24h")
                .contains("NO_USABLE_EVIDENCE=9")
                .contains("INVALID_SNAPSHOT=2")
                .contains("LLM_NOT_EVALUATED_READY=false");
    }

    @Test
    void warnsAgainWhenTheNextWindowOpens() {
        givenRows(rows(row("NO_USABLE_EVIDENCE", 14L)), rows(row("NO_USABLE_EVIDENCE", 9L)));

        monitor.refresh();
        clock.advance(Duration.ofHours(2));
        monitor.refresh();

        assertThat(warnings()).hasSize(2);
    }

    @Test
    void doesNotWarnWhenThereAreNoHeldEvents() {
        givenRows(rows(), rows());

        monitor.refresh();

        assertThat(warnings()).isEmpty();
        assertThat(meters.find(LlmOutboxHeldMonitor.HELD_GAUGE).gauges()).isEmpty();
    }

    @Test
    void doesNotWarnWhenTheHeldEventsAreRecent() {
        givenRows(rows(row("NO_USABLE_EVIDENCE", 14L)), rows());

        monitor.refresh();

        assertThat(warnings()).isEmpty();
    }

    @Test
    void theWarningReportsTheFlagWhenItIsEnabled() {
        monitor = new LlmOutboxHeldMonitor(repository, provider(meters), clock, true);
        givenRows(rows(row("NO_USABLE_EVIDENCE", 14L)), rows(row("NO_USABLE_EVIDENCE", 9L)));

        monitor.refresh();

        assertThat(warnings()).hasSize(1);
        assertThat(warnings().get(0)).contains("LLM_NOT_EVALUATED_READY=true");
    }

    @Test
    void worksWithoutAMeterRegistry() {
        monitor = new LlmOutboxHeldMonitor(repository,
                new StaticListableBeanFactory().getBeanProvider(MeterRegistry.class), clock, false);
        givenRows(rows(row("NO_USABLE_EVIDENCE", 14L)), rows(row("NO_USABLE_EVIDENCE", 9L)));

        monitor.refresh();

        assertThat(warnings()).hasSize(1);
    }

    private void givenRows(List<Object[]> held, List<Object[]> stale) {
        when(repository.countByStatusGroupedByLastError(LlmOutboxStatus.HELD)).thenReturn(held);
        when(repository.countByStatusCreatedBeforeGroupedByLastError(
                eq(LlmOutboxStatus.HELD), any(Instant.class))).thenReturn(stale);
    }

    private double gauge(String reason) {
        return meters.get(LlmOutboxHeldMonitor.HELD_GAUGE).tag("reason", reason).gauge().value();
    }

    private List<String> warnings() {
        return appender.list.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    private static Object[] row(String reason, long total) {
        return new Object[] {reason, total};
    }

    /** Evita que List.of aplane un único Object[] en varargs. */
    private static List<Object[]> rows(Object[]... values) {
        return List.of(values);
    }

    private static ObjectProvider<MeterRegistry> provider(MeterRegistry registry) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("meters", registry);
        return beans.getBeanProvider(MeterRegistry.class);
    }

    /** Reloj mutable para avanzar la ventana del WARN. */
    private static final class MutableClock extends Clock {

        /** Instante actual. */
        private Instant now;

        /** Crea el reloj. */
        MutableClock(Instant start) {
            this.now = start;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

        /** Adelanta el reloj. */
        void advance(Duration amount) {
            now = now.plus(amount);
        }
    }
}
