package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.EnvironmentEligibilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Mock M1 of the eligibility rule (HU-24): every attempt is eligible except
 * the ones listed in {@code app.assessment.mock.ineligible-attempts}, which
 * lets the ineligible scenario be demonstrated.
 */
@Component
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "true")
public final class MockEligibilityAdapter implements EnvironmentEligibilityPort {

    /** Module configuration. */
    private final AssessmentProperties properties;

    /**
     * Creates the adapter.
     * @param assessmentProperties module configuration
     */
    public MockEligibilityAdapter(AssessmentProperties assessmentProperties) {
        this.properties = assessmentProperties;
    }

    @Override
    public boolean isEligible(AttemptEntity attempt) {
        return !properties.mock().ineligibleAttempts().contains(attempt.getId());
    }
}
