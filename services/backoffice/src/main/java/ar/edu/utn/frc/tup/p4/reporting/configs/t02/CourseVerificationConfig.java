package ar.edu.utn.frc.tup.p4.reporting.configs.t02;

import ar.edu.utn.frc.tup.p4.common.integration.ManagedRestClientBuilders;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.T01ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.OrganizationSummaryProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.CourseOrganizationVerifier;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.CohortCourseOrganizationVerifier;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.UnverifiedCourseOrganizationVerifier;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Wires the check that the courses of an organization summary are of its
 * organization. It does not depend on reporting.export.names-enabled: it
 * has its own course-service client (app.integration.t02) and chooses its
 * mode with reporting.organization-summary.course-verification.
 */
// The @param of every bean dependency exceeds PMD CommentSize; Checkstyle requires them.
@SuppressWarnings("PMD.CommentSize")
@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({T02ClientProperties.class, OrganizationSummaryProperties.class})
@NoArgsConstructor
public class CourseVerificationConfig {

    /** Property that chooses the mode. */
    public static final String MODE_PROPERTY = "reporting.organization-summary.course-verification";

    /**
     * Enforcing verifier, the default. Without the service client secret it
     * still starts and every check fails closed with 503, like the token of
     * any other call to a peer; the startup log says so.
     * @param builders source of RestClient builders that propagate traceparent
     * @param gateway base URL of the Gateway
     * @param t02 settings of the course-service client
     * @param tokenProvider source of the per-organization service tokens
     * @return the verifier that asks course-service
     */
    @Bean
    @ConditionalOnProperty(name = MODE_PROPERTY, havingValue = "enforce", matchIfMissing = true)
    public CourseOrganizationVerifier cohortCourseOrganizationVerifier(ManagedRestClientBuilders builders,
            T01ClientProperties gateway, T02ClientProperties t02, ServiceTokenProvider tokenProvider) {
        if (!tokenProvider.isProvisioned()) {
            log.warn("The service client secret is not set: organization summaries fail with 503 "
                    + "until app.integration.service-client.client-secret is provided");
        }
        final RestClient courses = T02RestClientFactory.createForCohortVerification(builders.create(),
                gateway.getBaseUrl(), t02);
        return new CohortCourseOrganizationVerifier(courses, tokenProvider, t02);
    }

    /**
     * Verifier of the mode off: it accepts every course and never calls Courses.
     * @return the verifier that checks nothing
     */
    @Bean
    @ConditionalOnProperty(name = MODE_PROPERTY, havingValue = "off")
    public CourseOrganizationVerifier unverifiedCourseOrganizationVerifier() {
        log.warn("{}=off: the courses of an organization summary are NOT verified", MODE_PROPERTY);
        return new UnverifiedCourseOrganizationVerifier();
    }
}
