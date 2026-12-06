package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

/**
 * Wiring of the gateway identity filter. The filter is a bean of this configuration and
 * not a component, so the {@code @WebMvcTest} slices of the other controllers do not
 * pick it up, and it runs only where the security chain places it.
 */
@Configuration
@SuppressWarnings("PMD.CommentSize")
public class AssessmentWebConfiguration {

    /** Creates the filter placed in the security chain.
     * @param identities reads gateway-propagated identity headers
     * @param sessions loads assessment sessions
     * @param policy applies session state and scope authorization
     * @param contractVersions validates the assessment contract version
     * @param clock current time
     * @param json serializes problem responses
     * @param privatePath configured private API path prefix
     * @return the configured assessment identity filter
     */
    @Bean
    AssessmentGatewayIdentityFilter assessmentGatewayIdentityFilter(RequestAttemptIdentityPort identities,
            SessionStore sessions, SessionAccessPolicy policy, ContractVersionPolicy contractVersions,
            Clock clock, JsonMapper json, @Value("${app.api.private-path}") String privatePath) {
        return new AssessmentGatewayIdentityFilter(identities, sessions, policy, contractVersions,
                clock, json, privatePath);
    }

}
