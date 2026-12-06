package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.composition.infrastructure.WebStackProperties;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** The fallback to every stack is reported once per commit, never with what the provider said. */
class ComponentStackDispatchFallbackLogTest {

    private static final String SHA = "a".repeat(40);

    private ch.qos.logback.classic.Logger logger;

    private Level previousLevel;

    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void capture() {
        logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(ComponentStackDispatch.class);
        previousLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void release() {
        logger.detachAppender(appender);
        logger.setLevel(previousLevel);
    }

    private static ComponentStackDispatch dispatching(DeclaredComponentsReader reader) {
        WebStackProperties properties = new WebStackProperties();
        properties.setDispatchComponentStacks(true);
        return new ComponentStackDispatch(properties, id -> Optional.empty(), reader);
    }

    @Test
    void anAbsentEvaluationIsReportedOncePerCommitAndTheRepeatsAreDebug() {
        ComponentStackDispatch dispatch = dispatching((challengeId, testsSha) -> Optional.empty());

        dispatch.declaredAt("challenge-1", SHA);
        dispatch.declaredAt("challenge-1", SHA);
        dispatch.declaredAt("challenge-1", SHA);
        dispatch.declaredAt("challenge-1", "b".repeat(40));

        List<ILoggingEvent> warnings = appender.list.stream().filter(event -> event.getLevel() == Level.WARN)
                .toList();
        assertThat(warnings).hasSize(2);
        assertThat(warnings.get(0).getFormattedMessage()).contains("challenge-1", SHA, "every component stack");
        assertThat(appender.list.stream().filter(event -> event.getLevel() == Level.DEBUG)).hasSize(2);
    }

    @Test
    void aFailureIsReportedByItsClassNeverByItsMessage() {
        ComponentStackDispatch dispatch = dispatching((challengeId, testsSha) -> {
            throw new IllegalStateException("token ghs_SECRET rejected");
        });

        assertThat(dispatch.declaredAt("challenge-1", SHA)).isEmpty();

        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.get(0).getLevel()).isEqualTo(Level.WARN);
        assertThat(appender.list.get(0).getFormattedMessage()).contains("IllegalStateException")
                .doesNotContain("ghs_SECRET");
        assertThat(appender.list.get(0).getThrowableProxy()).isNull();
    }

    @Test
    void aReadEvaluationIsNotReported() {
        ComponentStackDispatch dispatch = dispatching((challengeId, testsSha) -> Optional.of(List.of("api")));

        assertThat(dispatch.declaredAt("challenge-1", SHA)).contains(List.of("api"));

        assertThat(appender.list).isEmpty();
    }
}
