package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;

import java.util.Arrays;
import java.util.Set;

/** Maps the gateway's assessment scope contract to internal permissions. */
public final class AssessmentScopeMapper {

    private AssessmentScopeMapper() { }

    /**
     * Converts comma-separated gateway scopes; unknown or empty input is denied.
     * @param header gateway-propagated assessment scopes
     * @return recognized internal scopes
     */
    public static Set<SessionScope> map(String header) {
        if (header == null || header.isBlank()) {
            throw new AssessmentAccessDeniedException();
        }
        Set<SessionScope> result = new java.util.HashSet<>();
        Arrays.stream(header.split(",")).map(String::trim).filter(value -> !value.isEmpty()).forEach(value -> {
            SessionScope scope = switch (value) {
                case "assessment.ingest" -> SessionScope.INGEST;
                case "assessment.git" -> SessionScope.GIT;
                case "assessment.ai" -> SessionScope.AI;
                case "assessment.submit" -> SessionScope.SUBMIT;
                default -> throw new AssessmentAccessDeniedException();
            };
            result.add(scope);
        });
        if (result.isEmpty()) {
            throw new AssessmentAccessDeniedException();
        }
        return Set.copyOf(result);
    }
}
