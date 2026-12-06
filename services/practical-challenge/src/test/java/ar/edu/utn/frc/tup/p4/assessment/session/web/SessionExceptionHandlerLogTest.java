package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingPepperNotConfiguredException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A desktop that retries a pairing against a misconfigured deployment must not flood the log. */
class SessionExceptionHandlerLogTest {

    private final SessionExceptionHandler handler = new SessionExceptionHandler();

    private ch.qos.logback.classic.Logger logger;

    private Level previousLevel;

    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void capture() {
        logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(SessionExceptionHandler.class);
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

    private List<ILoggingEvent> at(Level level) {
        return appender.list.stream().filter(event -> event.getLevel() == level).toList();
    }

    @Test
    void theFirstOccurrenceIsWarnedWithItsKindAndMessageAndTheResponseIsUnchanged() {
        ResponseEntity<ErrorApi> response = handler.notConfigured(new AssessmentMisconfiguredException(
                "composition.components.web.stack_id", "is unavailable: STACK_NOT_ENABLED"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(at(Level.WARN)).hasSize(1);
        assertThat(at(Level.WARN).get(0).getFormattedMessage()).contains("AssessmentMisconfiguredException",
                "composition.components.web.stack_id", "STACK_NOT_ENABLED");
    }

    @Test
    void repeatsOfTheSameProblemAreDebugAndAnotherProblemIsWarnedAgain() {
        AssessmentMisconfiguredException same = new AssessmentMisconfiguredException("a.setting", "is wrong");

        for (int retry = 0; retry < 5; retry++) {
            handler.notConfigured(same);
        }
        handler.notConfigured(new AssessmentMisconfiguredException("b.setting", "is wrong"));

        assertThat(at(Level.WARN)).hasSize(2);
        assertThat(at(Level.DEBUG)).hasSize(4);
    }

    @Test
    void theKindOfTheExceptionIsPartOfWhatMakesTwoProblemsTheSame() {
        handler.notConfigured(new PairingPepperNotConfiguredException());
        handler.notConfigured(AssessmentUnavailableException.because("The pairing code pepper is not configured"));

        assertThat(at(Level.WARN)).hasSize(2);
    }

    @Test
    void aMessageIsLoggedOnOneBoundedLine() {
        handler.notConfigured(AssessmentUnavailableException.because("first\nforged line\r" + "x".repeat(2000)));

        String line = at(Level.WARN).get(0).getFormattedMessage();
        assertThat(line).doesNotContain("\n").doesNotContain("\r");
        assertThat(line.length()).isLessThan(500);
        assertThat(line).endsWith("...");
    }

    @Test
    void aMissingMessageDoesNotBreakTheHandler() {
        ResponseEntity<ErrorApi> response = handler.notConfigured(AssessmentUnavailableException.because(null));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(at(Level.WARN)).hasSize(1);
    }
}
