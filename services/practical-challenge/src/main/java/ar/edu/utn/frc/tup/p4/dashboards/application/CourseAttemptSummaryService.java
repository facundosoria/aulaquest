package ar.edu.utn.frc.tup.p4.dashboards.application;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.CourseHttpConfiguration;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.CohortOrganizationResolver;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.config.OrganizationProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.dashboards.infrastructure.CourseAttemptSummaryRepository.ChallengeCounts;
import ar.edu.utn.frc.tup.p4.dashboards.infrastructure.CourseAttemptSummaryRepository.ChallengeScore;
import ar.edu.utn.frc.tup.p4.dashboards.infrastructure.CourseAttemptSummaryRepository.SubmissionTimes;
import ar.edu.utn.frc.tup.p4.dashboards.infrastructure.CourseAttemptSummaryRepository;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseAttemptSummaryResponse;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Builds the per course attempt dashboard (issue #256). A professor must be an active teacher of the course
 * cohort; administrators and managers do not need a teaching assignment. In multi-organization mode,
 * Courses confirms the cohort belongs to the caller organization before any aggregates are read.
 * Everything is aggregated by the database, so the
 * answer never carries a student identity, code or tutor content.
 */
@Service
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public class CourseAttemptSummaryService {

    /** Statuses of a correction that is a finished grade. */
    private static final Set<EngineCorrectionStatus> FINAL_STATUSES =
            Set.of(EngineCorrectionStatus.COMPLETED, EngineCorrectionStatus.NO_COMPILE);

    /** How far back the teacher key fallbacks are counted. */
    private static final Duration FALLBACK_WINDOW = Duration.ofDays(30);

    /** Decimals kept in the published averages. */
    private static final int SCALE = 1;

    /** Milliseconds in a minute, to express the time to submit in minutes. */
    private static final double MILLIS_PER_MINUTE = 60_000.0;

    /** Courses audience and registered cohort-read scope. */
    private static final String AUDIENCE = "course-service";

    /** Scope accepted by the tenant-scoped cohort operation. */
    private static final String SCOPE = "course.cohorts.read";

    /** Bounded read-only transaction for aggregate queries after external authorization. */
    private TransactionTemplate reads;

    /** Aggregate queries. */
    private final CourseAttemptSummaryRepository repository;

    /** Teaching assignment check shared by the teacher reads. */
    private final TeachingCourseAccessPolicy teachingAccess;

    /** Source of the generation instant. */
    private final Clock clock;

    /** Tenant identity of the caller, never used as proof of cohort ownership. */
    private final OrganizationAccess organizationAccess;

    /** Staged organization enforcement. */
    private final OrganizationProperties organizations;

    /** Timeout-aware client of the authoritative Courses source. */
    private final RestClient courses;

    /** Audience-scoped service credentials for Courses. */
    private final ServiceTokenClient tokens;

    /**
     * Creates the course dashboard with its authoritative organization boundary.
     * @param summaryRepository aggregate queries
     * @param courseAccess active teaching assignment policy
     * @param timeSource generation time
     * @param personOrganization caller organization identity
     * @param organizationMode staged enforcement mode
     * @param courseClient timeout-aware Courses client
     * @param serviceTokens audience-scoped token provider
     */
    public CourseAttemptSummaryService(CourseAttemptSummaryRepository summaryRepository,
            TeachingCourseAccessPolicy courseAccess, Clock timeSource, OrganizationAccess personOrganization,
            OrganizationProperties organizationMode,
            @Qualifier(CourseHttpConfiguration.CLIENT_BEAN) RestClient courseClient, ServiceTokenClient serviceTokens) {
        this.repository = summaryRepository;
        this.teachingAccess = courseAccess;
        this.clock = timeSource;
        this.organizationAccess = personOrganization;
        this.organizations = organizationMode;
        this.courses = courseClient;
        this.tokens = serviceTokens;
    }

    /**
     * Wires the local read-only transaction after the external access checks.
     * @param transactions local aggregate transaction manager
     */
    @Autowired
    public void setTransactions(PlatformTransactionManager transactions) {
        this.reads = new TransactionTemplate(transactions);
        this.reads.setReadOnly(true);
    }

    /**
     * Reads the dashboard of a course.
     * @param courseId the course cohort
     * @param callerId the gateway validated caller
     * @param canReadAnyCourse whether the caller may read any course without a teaching assignment
     * @return the aggregate figures
     * @throws AssessmentAccessDeniedException when a professor does not teach the course
     */
    public CourseAttemptSummaryResponse summarize(String courseId, String callerId, boolean canReadAnyCourse) {
        UUID organizationId = courseOrganization(courseId);
        if (!canReadAnyCourse && !teachingAccess.isActiveTeacherOf(callerId, courseId)) {
            throw new AssessmentAccessDeniedException();
        }
        return reads.execute(status -> aggregate(courseId, organizationId));
    }

    /**
     * Reads the dashboard of a course for a service principal. The organization is the one the service token
     * asserts, and Courses must confirm the cohort belongs to it before any aggregate is read.
     * @param courseId the course cohort
     * @return the aggregate figures
     */
    public CourseAttemptSummaryResponse summarizeForService(String courseId) {
        UUID organizationId = organizationAccess.currentServiceOrganization();
        requireCourse(courseId, organizationId);
        return reads.execute(status -> aggregate(courseId, organizationId));
    }

    /**
     * Checks that a professor teaches a course and that the course belongs to the caller organization, with the same
     * checks as {@link #summarize}, for the other teacher reads of the course.
     * @param courseId the course cohort
     * @param callerId the gateway validated caller
     * @return the organization to filter by, or null when it is not enforced
     * @throws AssessmentAccessDeniedException when the professor does not teach the course
     */
    public UUID authorizeProfessor(String courseId, String callerId) {
        UUID organizationId = courseOrganization(courseId);
        if (!teachingAccess.isActiveTeacherOf(callerId, courseId)) {
            throw new AssessmentAccessDeniedException();
        }
        return organizationId;
    }

    private static Map<String, Long> totals(List<CourseAttemptSummaryRepository.ChallengeTotal> rows) {
        return rows.stream().collect(Collectors.toMap(CourseAttemptSummaryRepository.ChallengeTotal::getChallengeId,
                row -> orZero(row.getTotal()), Long::sum));
    }

    private static int asInt(Long value) {
        return value == null ? 0 : Math.toIntExact(Math.min(value, Integer.MAX_VALUE));
    }

    private CourseAttemptSummaryResponse aggregate(String courseId, UUID organizationId) {
        List<ChallengeCounts> counts = repository.countByChallenge(courseId, organizationId);
        long total = counts.stream().mapToLong(row -> orZero(row.getAttempts())).sum();
        if (total == 0) {
            return new CourseAttemptSummaryResponse(courseId, clock.instant(), CourseAttemptSummaryResponse.NO_DATA,
                    new CourseAttemptSummaryResponse.Attempts(0, 0, 0, 0, 0), null,
                    new CourseAttemptSummaryResponse.Tutor(0, 0, 0, null), List.of());
        }
        long submitted = counts.stream().mapToLong(row -> orZero(row.getSubmitted())).sum();
        long late = counts.stream().mapToLong(row -> orZero(row.getLate())).sum();
        long pending = repository.countPendingReview(courseId, FINAL_STATUSES, organizationId);
        long interactions = repository.countTutorInteractions(courseId, organizationId);
        Map<String, Double> scores = repository.averageScoreByChallenge(courseId, FINAL_STATUSES, organizationId).stream()
                .collect(Collectors.toMap(ChallengeScore::getChallengeId, ChallengeScore::getAverageScore));
        Map<String, Long> aiPending = totals(repository.aiPendingByChallenge(courseId, organizationId));
        Map<String, Long> aiReview = totals(repository.aiReviewRequiredByChallenge(courseId, organizationId));
        Map<String, Long> fallbacks = totals(repository.teacherKeyFallbacksByChallenge(courseId,
                clock.instant().minus(FALLBACK_WINDOW), organizationId));
        List<CourseAttemptSummaryResponse.ChallengeFigures> challenges = counts.stream()
                .sorted(Comparator.comparing(ChallengeCounts::getChallengeId))
                .map(row -> new CourseAttemptSummaryResponse.ChallengeFigures(row.getChallengeId(), null,
                        orZero(row.getSubmitted()), orZero(row.getLate()),
                        round(scores.get(row.getChallengeId())),
                        asInt(aiPending.get(row.getChallengeId())), asInt(aiReview.get(row.getChallengeId())),
                        asInt(fallbacks.get(row.getChallengeId()))))
                .toList();
        return new CourseAttemptSummaryResponse(courseId, clock.instant(), CourseAttemptSummaryResponse.AVAILABLE,
                new CourseAttemptSummaryResponse.Attempts(total, submitted, total - submitted, late, pending),
                timeToSubmit(repository.submissionTimes(courseId, organizationId)),
                new CourseAttemptSummaryResponse.Tutor(repository.countTutorStudents(courseId, organizationId),
                        repository.countTutorAttempts(courseId, organizationId), interactions,
                        round((double) interactions / total)), challenges);
    }

    private UUID courseOrganization(String courseId) {
        UUID organizationId = organizationAccess.currentPersonOrganization();
        requireCourse(courseId, organizationId);
        return organizationId;
    }

    private void requireCourse(String courseId, UUID organizationId) {
        if (organizationId == null || courseId == null || !courseId.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) {
            throw new ResourceNotFoundException();
        }
        try {
            try {
                readCourse(courseId, organizationId);
            } catch (HttpClientErrorException.Unauthorized unauthorized) {
                tokens.invalidate(AUDIENCE, SCOPE, organizationId);
                readCourse(courseId, organizationId);
            }
        } catch (HttpClientErrorException.NotFound missing) {
            throw courseNotFound(missing);
        } catch (RestClientException failure) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The course organization could not be confirmed", failure);
        }
    }

    private void readCourse(String courseId, UUID organizationId) {
        JsonNode response = courses.get()
                .uri(CohortOrganizationResolver.withOrganization("/api/course/course-cohorts/{id}", organizationId),
                        courseId)
                .headers(headers -> headers.setBearerAuth(tokens.token(AUDIENCE, SCOPE, organizationId)))
                .retrieve().body(JsonNode.class);
        if (response == null || !response.isObject() || !response.has("id") || !response.get("id").isTextual()
                || !courseId.equalsIgnoreCase(response.get("id").asText())) {
            throw new ResourceNotFoundException();
        }
    }

    private static ResourceNotFoundException courseNotFound(RuntimeException cause) {
        ResourceNotFoundException notFound = new ResourceNotFoundException();
        notFound.initCause(cause);
        return notFound;
    }

    private static CourseAttemptSummaryResponse.TimeToSubmit timeToSubmit(List<SubmissionTimes> times) {
        List<Double> minutes = times.stream()
                .map(row -> Duration.between(row.getStartedAt(), row.getSubmittedAt()).toMillis() / MILLIS_PER_MINUTE)
                .map(value -> Math.max(0.0, value)).sorted().toList();
        if (minutes.isEmpty()) {
            return new CourseAttemptSummaryResponse.TimeToSubmit(null, null);
        }
        int middle = minutes.size() / 2;
        double median = minutes.size() % 2 == 1 ? minutes.get(middle)
                : (minutes.get(middle - 1) + minutes.get(middle)) / 2;
        double average = minutes.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        return new CourseAttemptSummaryResponse.TimeToSubmit(round(average), round(median));
    }

    private static long orZero(Long value) {
        return value == null ? 0 : value;
    }

    private static Double round(Double value) {
        return value == null ? null : BigDecimal.valueOf(value).setScale(SCALE, RoundingMode.HALF_UP).doubleValue();
    }
}
