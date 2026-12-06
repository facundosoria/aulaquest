package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.dtos.course.CohortParticipantPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.course.CohortParticipantResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.course.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.course.CourseCohortPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.course.StudentCohortEnrollmentResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * The Cursos listings of {@link GatewayCourseCohortClient} (US-7382 T01):
 * the enrollments of a student and the cohorts of a professor. It knows
 * their paths, query parameters and reply DTOs, and shares the client's
 * Gateway connection, token and logger.
 *
 * <p>Only an HTTP {@code 200} with a body is an answer; an empty listing is
 * a {@code 200} with no items. Any error status, a {@code 403} (Mercado
 * lacks the scope) or a {@code 404} (the route is missing) included, raises
 * {@link CourseServiceUnavailableException}: an error is never turned into
 * an empty or partial list. A log line carries the listing name, the status
 * and the Gateway type or the simple class name of the cause: never the
 * user id, the body, the token or a cause message.</p>
 */
final class GatewayCourseListings {

    /**
     * Logger of {@link GatewayCourseCohortClient}, so every Cursos call logs
     * under one name.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GatewayCourseCohortClient.class);

    /**
     * Route of the student enrollments listing below the Cursos base path.
     */
    static final String ENROLLMENTS_ROUTE = "/enrollments";

    /**
     * Query parameter that carries the student id.
     */
    static final String STUDENT_PARAM = "student_id";

    /**
     * Route of the course cohorts listing below the Cursos base path.
     */
    static final String COHORTS_ROUTE = "/course-cohorts";

    /**
     * Query parameter that carries the professor id.
     */
    static final String PROFESSOR_PARAM = "professor_id";

    /**
     * Query parameter that carries the cohort status filter.
     */
    static final String STATUS_PARAM = "status";

    /**
     * Query parameter that carries the zero-based page index.
     */
    static final String PAGE_PARAM = "page";

    /**
     * Query parameter that carries the page size.
     */
    static final String SIZE_PARAM = "size";

    /**
     * Size of each page asked for when listing the cohorts of a professor.
     */
    static final int PROFESSOR_COHORTS_PAGE_SIZE = 50;

    /**
     * Cohort status that opens a market; also the filter of the cohorts
     * listing.
     */
    static final String ACTIVE_STATUS = "ACTIVE";

    /**
     * Enrollment status that makes a student count in a cohort.
     */
    static final String VALIDATED_STATUS = "VALIDATED";

    /**
     * Name of the student enrollments listing in the log lines.
     */
    private static final String ENROLLMENTS_LISTING = "enrollments";

    /**
     * Name of the professor cohorts listing in the log lines.
     */
    private static final String COHORTS_LISTING = "professor cohorts";

    /**
     * Route suffix for cohort participants below a course cohort.
     */
    static final String PARTICIPANTS_SUFFIX = "/participants";

    /**
     * Query parameter that carries the participant role filter.
     */
    static final String ROLE_PARAM = "role";

    /**
     * Participant role value for students.
     */
    static final String STUDENT_ROLE = "STUDENT";

    /**
     * Size of each page asked for when listing cohort participants
     * (US-9479 T02: max 100).
     */
    static final int COHORT_PARTICIPANTS_PAGE_SIZE = 100;

    /**
     * Name of the cohort participants listing in the log lines.
     */
    private static final String PARTICIPANTS_LISTING = "cohort participants";

    /**
     * Gateway client of {@link GatewayCourseCohortClient}, with the Cursos
     * token interceptor.
     */
    private final RestClient restClient;

    /**
     * Gateway route of the student enrollments listing.
     */
    private final String enrollmentsPath;

    /**
     * Gateway route of the course cohorts listing.
     */
    private final String cohortsPath;

    /**
     * Builds the listings on top of the client's Gateway connection.
     *
     * @param cursosClient Gateway client with the Cursos token interceptor
     * @param basePath configured Cursos base path
     */
    GatewayCourseListings(RestClient cursosClient, String basePath) {
        this.restClient = cursosClient;
        this.enrollmentsPath = basePath + ENROLLMENTS_ROUTE;
        this.cohortsPath = basePath + COHORTS_ROUTE;
    }

    /**
     * Lists the validated enrollments of a student in active cohorts.
     *
     * @param studentId id of the student, not blank; sent to Cursos and
     *         never logged
     * @return the enrollments that open a market
     * @throws CourseServiceUnavailableException when Cursos gave no answer
     */
    List<StudentCohortEnrollmentResponseDto> studentEnrollments(String studentId) {
        StudentCohortEnrollmentResponseDto[] enrollments = fetch(ENROLLMENTS_LISTING,
                builder -> builder.path(enrollmentsPath).queryParam(STUDENT_PARAM, "{s}").build(studentId),
                StudentCohortEnrollmentResponseDto[].class);
        return Stream.of(enrollments).filter(GatewayCourseListings::isValidatedActiveEnrollment).toList();
    }

    /**
     * Lists the active cohorts of a professor, page after page until the
     * last one. A failure on any page fails the whole listing.
     *
     * @param professorId id of the professor, not blank; sent to Cursos and
     *         never logged
     * @return every active cohort of the professor, unmodifiable
     * @throws CourseServiceUnavailableException when Cursos gave no answer
     *         for a page
     */
    List<CourseCohortItemResponseDto> professorCohorts(String professorId) {
        List<CourseCohortItemResponseDto> cohorts = new ArrayList<>();
        int page = 0;
        CourseCohortPageResponseDto reply;
        do {
            reply = professorCohortsPage(professorId, page);
            cohorts.addAll(reply.content());
            page++;
        } while (!reply.content().isEmpty() && reply.totalPages() != null && page < reply.totalPages());
        return Collections.unmodifiableList(cohorts);
    }

    /**
     * Lists the validated students of a course cohort with their display
     * name, page after page until the last one. A failure on any page fails
     * the whole listing.
     *
     * @param courseId id of the course cohort, not blank; sent to Cursos
     * @return every active validated student in the cohort, without
     *         duplicates (the first one listed wins)
     * @throws CourseServiceUnavailableException when Cursos gave no answer
     */
    List<CohortStudent> cohortStudents(String courseId) {
        Map<String, CohortStudent> students = new LinkedHashMap<>();
        int page = 0;
        CohortParticipantPageResponseDto reply;
        do {
            reply = cohortParticipantsPage(courseId, page);
            if (reply.content() != null) {
                for (CohortParticipantResponseDto participant : reply.content()) {
                    if (participant != null && VALIDATED_STATUS.equalsIgnoreCase(participant.status())
                            && participant.userId() != null && !participant.userId().isBlank()) {
                        students.putIfAbsent(participant.userId(), toStudent(participant));
                    }
                }
            }
            page++;
        } while (!reply.content().isEmpty() && reply.totalPages() != null && page < reply.totalPages());
        return List.copyOf(students.values());
    }

    /**
     * Maps a participant of Cursos to a student: its user id and full name.
     *
     * @param participant the participant, with a user id
     * @return the student; its display name is {@code null} when Cursos sent none
     */
    private static CohortStudent toStudent(CohortParticipantResponseDto participant) {
        return new CohortStudent(participant.userId(), participant.fullName());
    }

    /**
     * Tells whether an enrollment is {@code VALIDATED} and belongs to an
     * {@code ACTIVE} cohort, the only ones that open a market.
     *
     * @param enrollment the enrollment to inspect
     * @return {@code true} when the enrollment counts
     */
    private static boolean isValidatedActiveEnrollment(StudentCohortEnrollmentResponseDto enrollment) {
        return enrollment != null
                && VALIDATED_STATUS.equalsIgnoreCase(enrollment.enrollmentStatus())
                && ACTIVE_STATUS.equalsIgnoreCase(enrollment.cohortStatus());
    }

    /**
     * Asks Cursos for one page of the active cohorts of a professor.
     *
     * @param professorId id of the professor
     * @param page zero-based page index
     * @return the page
     * @throws CourseServiceUnavailableException when Cursos gave no page
     */
    private CourseCohortPageResponseDto professorCohortsPage(String professorId, int page) {
        return fetch(COHORTS_LISTING, builder -> builder.path(cohortsPath)
                        .queryParam(PROFESSOR_PARAM, "{p}")
                        .queryParam(STATUS_PARAM, ACTIVE_STATUS)
                        .queryParam(PAGE_PARAM, "{page}")
                        .queryParam(SIZE_PARAM, "{size}")
                        .build(professorId, page, PROFESSOR_COHORTS_PAGE_SIZE),
                CourseCohortPageResponseDto.class);
    }

    /**
     * Asks Cursos for one page of the student participants of a cohort.
     *
     * @param courseId id of the course cohort
     * @param page zero-based page index
     * @return the page
     * @throws CourseServiceUnavailableException when Cursos gave no page
     */
    private CohortParticipantPageResponseDto cohortParticipantsPage(String courseId, int page) {
        return fetch(PARTICIPANTS_LISTING, builder -> builder.path(cohortsPath + "/{courseId}" + PARTICIPANTS_SUFFIX)
                        .queryParam(ROLE_PARAM, STUDENT_ROLE)
                        .queryParam(PAGE_PARAM, "{page}")
                        .queryParam(SIZE_PARAM, "{size}")
                        .build(courseId, page, COHORT_PARTICIPANTS_PAGE_SIZE),
                CohortParticipantPageResponseDto.class);
    }

    /**
     * Performs a listing call.
     *
     * @param listing name of the listing, for the log line
     * @param uri builds the listing URI
     * @param type type of the reply body
     * @param <T> type of the reply body
     * @return the reply body
     * @throws CourseServiceUnavailableException when Cursos gave no answer
     */
    private <T> T fetch(String listing, Function<UriBuilder, URI> uri, Class<T> type) {
        ResponseEntity<T> entity;
        try {
            entity = restClient.get()
                    .uri(builder -> uri.apply(GatewayCourseCohortClient.withOrganization(builder)))
                    .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON)
                    .retrieve()
                    .toEntity(type);
        } catch (HttpStatusCodeException e) {
            String gateway = GatewayProblemTypes.find(e.getResponseBodyAsByteArray()).orElse("none");
            LOGGER.warn("Cursos refused the {} listing: status={}, gatewayType={}", listing,
                    e.getStatusCode().value(), gateway);
            throw new CourseServiceUnavailableException(e);
        } catch (RuntimeException e) {
            throw failure(listing, e, null);
        }
        HttpStatusCode status = entity.getStatusCode();
        if (!HttpStatus.OK.isSameCodeAs(status)) {
            throw failure(listing, new IllegalStateException("Unexpected Cursos status " + status.value()), status);
        }
        T body = entity.getBody();
        if (body == null) {
            throw failure(listing, new IllegalStateException("Cursos answered without a body"), status);
        }
        return body;
    }

    /**
     * Logs a failed listing call and builds the exception to throw. The log
     * line holds no user id, body or cause message.
     *
     * @param listing name of the listing
     * @param cause what went wrong; only its simple class name is logged
     * @param status the status of the reply, or {@code null} when there is
     *         none
     * @return the exception that carries the cause
     */
    private static CourseServiceUnavailableException failure(String listing, Throwable cause,
            HttpStatusCode status) {
        String statusPart = status == null ? "" : ", status=" + status.value();
        LOGGER.warn("Cursos {} listing failed: error={}{}", listing, cause.getClass().getSimpleName(), statusPart);
        return new CourseServiceUnavailableException(cause);
    }
}
