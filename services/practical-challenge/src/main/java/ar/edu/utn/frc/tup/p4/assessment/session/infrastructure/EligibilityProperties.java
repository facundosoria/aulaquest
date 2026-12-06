package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Setting of the eligibility rule of the assessment environment. There is deliberately no
 * default: until GIT-013 is enforced, an unset mode keeps the eligibility closed.
 *
 * @param mode the explicit opt-in rule, or {@code null} when none is configured
 */
@ConfigurationProperties(prefix = "app.assessment.eligibility")
@SuppressWarnings("PMD.CommentSize")
public record EligibilityProperties(Mode mode) {

    /**
     * The rules an attempt can be judged by once explicitly enabled.
     */
    public enum Mode {

        /**
         * Eligible when the attempt has a repository URL. It does NOT enforce GIT-013 (a
         * repository generated from a sanitised template): never enable it in production.
         */
        ATTEMPT_HAS_REPOSITORY
    }
}
