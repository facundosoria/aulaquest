package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Typed configuration of the course teaching-membership boundary (issue #76).
 *
 * @param membershipsPath Gateway path template with the {@code {courseCohortId}}
 *        and {@code {userId}} placeholders
 * @param audience service-token audience
 * @param scope service-token scope
 * @param connectTimeout TCP connection timeout
 * @param readTimeout maximum membership response time
 */
@ConfigurationProperties(prefix = "app.assessment.course")
@SuppressWarnings("PMD.CommentSize")
public record TeachingMembershipProperties(String membershipsPath, String audience, String scope,
        Duration connectTimeout, Duration readTimeout) {

    /** Cohort placeholder of the path template. */
    static final String COHORT_PLACEHOLDER = "{courseCohortId}";

    /** User placeholder of the path template. */
    static final String USER_PLACEHOLDER = "{userId}";

    /** Validates every operational property at startup. */
    public TeachingMembershipProperties {
        requireText(membershipsPath, "app.assessment.course.memberships-path");
        if (!membershipsPath.contains(COHORT_PLACEHOLDER) || !membershipsPath.contains(USER_PLACEHOLDER)) {
            throw new IllegalArgumentException(
                    "app.assessment.course.memberships-path must carry the cohort and user placeholders");
        }
        requireText(audience, "app.assessment.course.audience");
        requireText(scope, "app.assessment.course.scope");
        requirePositive(connectTimeout, "app.assessment.course.connect-timeout");
        requirePositive(readTimeout, "app.assessment.course.read-timeout");
    }

    private static void requireText(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(property + " cannot be blank");
        }
    }

    private static void requirePositive(Duration value, String property) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(property + " must be positive");
        }
    }
}
