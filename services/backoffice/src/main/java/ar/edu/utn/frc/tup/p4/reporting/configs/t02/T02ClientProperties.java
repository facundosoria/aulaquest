package ar.edu.utn.frc.tup.p4.reporting.configs.t02;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * Settings of the HTTP clients to course-service (T02, Cursos y Matricula)
 * (app.integration.t02): the teacher membership of a cohort, only with
 * reporting.access.t02-membership-enabled, and the effective configuration of
 * a cohort, only with reporting.access.t02-course-config-enabled.
 */
@Getter
@Setter
@NoArgsConstructor
@Validated
@ConfigurationProperties(prefix = "app.integration.t02")
public class T02ClientProperties {

    /** Default connect timeout, in ms: a membership check sits on the path of a report. */
    private static final long DEFAULT_CONNECT_TIMEOUT_MS = 2_000L;

    /** Default read timeout, in ms. */
    private static final long DEFAULT_READ_TIMEOUT_MS = 2_500L;

    /** Default attempts of a read: the first one plus one retry. */
    private static final int DEFAULT_MAX_READ_ATTEMPTS = 2;

    /** Default pause between read attempts, in ms. */
    private static final long DEFAULT_RETRY_BACKOFF_MS = 200L;

    /** course-service base path behind the Gateway. */
    @NotBlank
    private String basePath = "/api/course";

    /** Audience of the service token: the Eureka id of course-service. */
    @NotBlank
    private String audience = "course-service";

    /** Scope that course-service checks on the service teaching membership lookup. */
    @NotBlank
    private String membershipScope = "course.teaching-membership.read";

    /** Scope that course-service checks on the read of a cohort (course verification). */
    @NotBlank
    private String cohortScope = "course.cohorts.read";

    /** Read of a cohort under the base path, by {courseCohortId}. */
    @NotBlank
    private String cohortPath = "/course-cohorts/{courseCohortId}";

    /** Paginated read of an organization's cohorts under the base path. */
    @NotBlank
    private String organizationCohortsPath = "/course-cohorts/by-organization";

    /** Scope that course-service checks on the cohort configuration read. */
    @NotBlank
    private String courseConfigScope = "course.parameters.read";

    /**
     * Effective configuration of a cohort, relative to the base path; the
     * {courseCohortId} variable is the cohort. Assumed until T02 confirms it.
     */
    @NotBlank
    private String courseConfigPath = "/course-cohorts/{courseCohortId}/configuration";

    /**
     * Cohort roles that count as teaching staff, the three staff roles of
     * course-service (CohortProfessorRole); a student never does.
     */
    @NotEmpty
    private List<String> teacherRoles = List.of("GESTOR", "PROFESSOR", "PROFESSOR_READ_ONLY");

    /** Connect timeout, in ms. */
    @Positive
    private long connectTimeoutMs = DEFAULT_CONNECT_TIMEOUT_MS;

    /** Read timeout, in ms. */
    @Positive
    private long readTimeoutMs = DEFAULT_READ_TIMEOUT_MS;

    /** Total attempts of a GET, the first one included. */
    @Min(1)
    private int maxReadAttempts = DEFAULT_MAX_READ_ATTEMPTS;

    /** Pause between read attempts, in ms. */
    @Min(0)
    private long retryBackoffMs = DEFAULT_RETRY_BACKOFF_MS;
}
