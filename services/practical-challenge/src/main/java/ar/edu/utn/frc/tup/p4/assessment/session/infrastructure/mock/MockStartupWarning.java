package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;

import jakarta.annotation.PostConstruct;

import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Warns at startup that part of the assessment module runs on mocks, so nobody
 * mistakes the answers for the real rules. M3 is listed only while the session
 * events really stay in memory: with the mocks on PostgreSQL they go to the
 * event store and are durable.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "true")
public class MockStartupWarning {

    /** Configuration of the mocks. */
    private final AssessmentProperties properties;

    /**
     * Creates the warning.
     * @param assessmentProperties configuration of the mocks
     */
    public MockStartupWarning(AssessmentProperties assessmentProperties) {
        this.properties = assessmentProperties;
    }

    /** Logs the active mocks. */
    @PostConstruct
    void warn() {
        String events = properties.mock().inMemoryEvents()
                ? "M3 SessionEventSink in memory (H2 only), "
                : "";
        log.warn("Assessment mocks ACTIVE: M1 EnvironmentEligibilityPort (HU-24 pending), "
                + "M2 AttemptDeadlinePort (T03 pending), " + events
                + "M4 ChallengeEnvironmentPort (T02 pending), M5 GitRemotePort (configured proxy URL), "
                + "M8 AttemptClosePort (HU-25, HU-26 pending)");
    }
}
