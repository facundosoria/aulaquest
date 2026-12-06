package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentAccessToken;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentAccessTokenIssuerPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Local mock credential issuer; production issuance is provided by Users. */
@Component
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "true")
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class MockAssessmentAccessTokenAdapter implements AssessmentAccessTokenIssuerPort {

    @Override
    public AssessmentAccessToken issue(String studentId, String attemptId, Instant expiresAt) {
        String id = UUID.randomUUID().toString();
        return new AssessmentAccessToken("mock.assessment." + id, "Bearer", expiresAt, id);
    }
}
