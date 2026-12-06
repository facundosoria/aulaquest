package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Reads the attempt identity that the gateway propagated after validating the JWT. */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class GatewayRequestAttemptIdentityAdapter implements RequestAttemptIdentityPort {

    /** Assessment principal type injected by the gateway. */
    private static final String ASSESSMENT_TYPE = "assessment";

    @Override
    public Optional<String> attemptId(HttpServletRequest request) {
        if (!ASSESSMENT_TYPE.equals(request.getHeader(IdentityHeaders.PRINCIPAL_TYPE))) {
            return Optional.empty();
        }
        String attemptId = request.getHeader(IdentityHeaders.ATTEMPT_ID);
        return attemptId == null || attemptId.isBlank() ? Optional.empty() : Optional.of(attemptId.trim());
    }
}
