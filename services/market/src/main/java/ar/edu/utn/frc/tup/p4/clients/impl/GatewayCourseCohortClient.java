package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCallOrganization;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.configs.CourseClientProperties;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.HttpClientConfig;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenConfig;
import ar.edu.utn.frc.tup.p4.dtos.course.CohortMembershipResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.course.CourseCohortDetailResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.course.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.course.StudentCohortEnrollmentResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.util.UriBuilder;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Real {@link CourseCohortClient}: asks Cursos through the API Gateway
 * (US-5202 T01, US-7343 T04). It knows the Cursos membership contract
 * {@code GET /course-cohorts/{id}/membership?user_id=}, and the end date
 * (Task #9331) of {@code GET /course-cohorts/{id}}; the
 * listings of US-7382 T01 live in {@link GatewayCourseListings}.
 *
 * <p>Only an HTTP {@code 200} with a parseable body decides a membership. A
 * {@code 404} of Cursos means the cohort is not available; a {@code 403} of
 * Cursos means Mercado lacks the scope (US-7343 T05). Every other outcome
 * raises {@link CourseServiceUnavailableException} with a cause, and so does
 * a lookup the circuit breaker rejects, with no request. No log line
 * carries the user id, the reply body, the token or a cause message; lines
 * hold only the cohort id, status, counters, failure rate, breaker state
 * and the simple class name of the cause or the matched Gateway type.</p>
 *
 * <p>The Cursos client is derived from the Gateway client with
 * {@code mutate()} so the trace interceptor stays, and the token interceptor
 * is appended LAST: nothing after it can replace the {@code Authorization}
 * header, and the interceptor chain that Spring 7 re-runs on its {@code 401}
 * retry ends with it.</p>
 */
@Component
@SuppressWarnings("PMD.GodClass")
public class GatewayCourseCohortClient implements CourseCohortClient {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GatewayCourseCohortClient.class);

    /**
     * Request attribute key for the per-request membership cache (US-7362).
     */
    private static final String REQUEST_CACHE_ATTRIBUTE = GatewayCourseCohortClient.class.getName() + ".memberships";

    /**
     * Request attribute key for the per-request cohort end date cache
     * (Task #9331).
     */
    private static final String END_DATE_CACHE_ATTRIBUTE = GatewayCourseCohortClient.class.getName() + ".endDates";

    /**
     * Name of the membership call in log lines.
     */
    private static final String MEMBERSHIP_CALL = "membership";

    /**
     * Name of the cohort call in log lines.
     */
    private static final String COHORT_CALL = "cohort";

    /**
     * Route of the membership lookup below the Cursos base path;
     * {@code {c}} is the cohort id.
     */
    static final String MEMBERSHIP_ROUTE = "/course-cohorts/{c}/membership";

    /**
     * Route of the cohort lookup below the Cursos base path (Task #9331);
     * {@code {c}} is the cohort id.
     */
    static final String COHORT_ROUTE = "/course-cohorts/{c}";

    /**
     * Query parameter that carries the user id.
     */
    static final String USER_PARAM = "user_id";

    /**
     * Query parameter a service principal uses to assert its organization to
     * Cursos. The Gateway only sends the organization of a person, as the
     * {@link IdentityHeaders#ORGANIZATION_ID} header, so Market forwards it
     * here when calling Cursos with its own service token.
     */
    static final String ORGANIZATION_PARAM = "organization_id";

    /**
     * Gateway client that appends the Cursos token interceptor last.
     */
    private final RestClient restClient;

    /**
     * Gateway route of the membership lookup: the configured base path
     * followed by {@link #MEMBERSHIP_ROUTE}.
     */
    private final String membershipPath;

    /**
     * Gateway route of the cohort lookup: the configured base path followed
     * by {@link #COHORT_ROUTE}.
     */
    private final String cohortPath;

    /**
     * The student enrollments and professor cohorts listings, on the same
     * Gateway client (US-7382 T01).
     */
    private final GatewayCourseListings listings;

    /**
     * Decisions of the membership retry (US-8067 T01).
     */
    private final CourseRetryPolicy retryPolicy;

    /**
     * Guards the lookups that reach Cursos with the circuit breaker (US-8067 T02).
     */
    private final CourseCircuitBreaker breaker;

    /**
     * Bounds the Gateway rejection and scope refusal WARNs (US-8067 T02).
     */
    private final CourseWarningThrottle throttle;

    /**
     * Keeps the students of a course for a few seconds (US-9478 / Task-9556).
     */
    private final CohortRosterCache rosterCache;

    /**
     * Builds the client on top of the shared Gateway client, with the base
     * path and timeouts of {@link CourseClientProperties} (US-7343 T02).
     *
     * @param gatewayRestClient client pointed at the API Gateway, left untouched
     * @param tokenInterceptor interceptor that sends the Cursos service token
     * @param properties base path, timeouts and retry settings of the call
     * @param studentsCache short cache of the students of a course
     *        (US-9478 / Task-9556)
     */
    @Autowired
    public GatewayCourseCohortClient(
            @Qualifier(HttpClientConfig.GATEWAY_CLIENT_BEAN) RestClient gatewayRestClient,
            @Qualifier(ServiceTokenConfig.COURSE_TOKEN_INTERCEPTOR) ClientHttpRequestInterceptor tokenInterceptor,
            CourseClientProperties properties, CohortRosterCache studentsCache) {
        this(gatewayRestClient, tokenInterceptor, properties,
                new CourseRetryPolicy(properties, System::nanoTime, Thread::sleep),
                new CourseCircuitBreaker(properties, Clock.systemUTC(), LOGGER),
                new CourseWarningThrottle(properties, System::nanoTime, LOGGER), studentsCache);
    }

    GatewayCourseCohortClient(RestClient gatewayRestClient, ClientHttpRequestInterceptor tokenInterceptor,
            CourseClientProperties properties, CourseRetryPolicy policy, CourseCircuitBreaker circuitBreaker,
            CourseWarningThrottle warnings, CohortRosterCache studentsCache) {
        this.rosterCache = studentsCache;
        this.retryPolicy = policy;
        this.breaker = circuitBreaker;
        this.throttle = warnings;
        this.membershipPath = properties.getBasePath() + MEMBERSHIP_ROUTE;
        this.cohortPath = properties.getBasePath() + COHORT_ROUTE;
        NoRedirectRequestFactory requestFactory = new NoRedirectRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));
        this.restClient = gatewayRestClient.mutate()
                .requestFactory(requestFactory)
                .requestInterceptor(tokenInterceptor)
                .build();
        this.listings = new GatewayCourseListings(restClient, properties.getBasePath());
    }

    /**
     * {@inheritDoc}
     *
     * <p>A {@code 404} of Cursos (cohort not available) answers
     * {@link CohortMembership#none()}, like a blank id; a {@code 403} of
     * Cursos (missing scope) is unavailable (US-7343 T05).</p>
     *
     * <p>When called within an HTTP request context, successful results are
     * memoized for the duration of the request so repeated checks for the
     * same cohort and user do not repeat the remote call (US-7362). Calls
     * outside of an HTTP request or resulting in an exception are not
     * cached.</p>
     *
     * <p>The cache is a plain {@code HashMap}, not thread-safe: it relies on
     * {@link RequestContextHolder} not being inherited by other threads, so
     * a call from another thread (e.g. a parallel stream) skips the cache.</p>
     */
    @Override
    public CohortMembership findMembership(String cohortId, String userId) {
        if (isBlank(cohortId) || isBlank(userId)) {
            return CohortMembership.none();
        }
        return RequestMemo.memoized(REQUEST_CACHE_ATTRIBUTE, cohortId + '\u0000' + userId,
                () -> breaker.execute(cap -> lookup(cohortId, userId, cap)));
    }

    /**
     * {@inheritDoc}
     *
     * <p>Asks {@code GET /course-cohorts/{id}} under the same circuit
     * breaker, attempt cap, retry, rejection rules and per-request
     * memoization as the membership lookup (US-8067 T02): a rejected lookup
     * is unavailable with no request, and its failures count toward the
     * breaker. A {@code 404} of Cursos or a cohort that is not
     * {@code ACTIVE} is empty; a missing or non-ISO {@code end_date} is
     * unavailable, never unlimited.</p>
     */
    @Override
    public Optional<LocalDate> findCohortEndDate(String cohortId) {
        if (isBlank(cohortId)) {
            return Optional.empty();
        }
        return RequestMemo.memoized(END_DATE_CACHE_ATTRIBUTE, cohortId, () -> breaker.execute(cap -> exchange(
                cohortId, COHORT_CALL, () -> fetchCohort(cohortId), EndDateReader::read, Optional.empty(), cap)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<StudentCohortEnrollmentResponseDto> listStudentEnrollments(String studentId) {
        return isBlank(studentId) ? List.of() : listings.studentEnrollments(studentId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<CourseCohortItemResponseDto> listProfessorCohorts(String professorId) {
        return isBlank(professorId) ? List.of() : listings.professorCohorts(professorId);
    }

    /**
     * {@inheritDoc}
     *
     * <p>The listing is run as {@code organizationId}, so a caller with no
     * HTTP request (the goal notification dispatch job) still asserts the
     * organization of the goal to Cursos; within a request the Gateway header
     * keeps precedence, as on every other call.</p>
     */
    @Override
    public CohortStudentRoster listCohortStudents(UUID organizationId, String courseId) {
        if (isBlank(courseId)) {
            return new CohortStudentRoster(true, List.of());
        }
        return rosterCache.get(organizationId, courseId, id -> CourseCallOrganization.runAs(organizationId,
                () -> new CohortStudentRoster(true, listings.cohortStudents(id))));
    }

    /**
     * Tells whether an id is missing, empty or only whitespace.
     *
     * @param id the id to check, may be {@code null}
     * @return {@code true} when the id cannot identify anything
     */
    private static boolean isBlank(String id) {
        return id == null || id.isBlank();
    }

    /**
     * Organization of the caller, read from the Gateway header
     * {@link IdentityHeaders#ORGANIZATION_ID} that the controllers already
     * trust, or else the one bound with {@link CourseCallOrganization#runAs}
     * by an asynchronous caller. Without either it is empty so the call stays
     * fail-closed: Cursos answers {@code 404}.
     *
     * @return the organization of the caller, or empty
     */
    public static Optional<String> callerOrganization() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            String value = attributes.getRequest().getHeader(IdentityHeaders.ORGANIZATION_ID);
            if (value != null && !value.isBlank()) {
                return Optional.of(value.trim());
            }
        }
        return CourseCallOrganization.current();
    }

    /**
     * Adds the organization of the caller to a Cursos URI being built, when
     * there is one.
     *
     * @param builder the URI builder of the Cursos call
     * @return the same builder, with the organization query parameter when known
     */
    static UriBuilder withOrganization(UriBuilder builder) {
        return callerOrganization()
                .map(organization -> builder.queryParam(ORGANIZATION_PARAM, organization))
                .orElse(builder);
    }

    /**
     * Resolves a membership through {@link #exchange}: a Cursos {@code 404}
     * is {@link CohortMembership#none()}.
     *
     * @param cohortId id of the cohort
     * @param userId id of the user, sent to Cursos and never logged
     * @param attemptCap most attempts the breaker allows this lookup
     * @return the membership
     * @throws CourseServiceUnavailableException when the lookup has no decision
     */
    private CohortMembership lookup(String cohortId, String userId, int attemptCap) {
        return exchange(cohortId, MEMBERSHIP_CALL, () -> fetch(cohortId, userId), this::interpret,
                CohortMembership.none(), attemptCap);
    }

    /**
     * Calls Cursos with at most the attempts the retry policy and the
     * breaker's cap allow (US-8067 T01, T02). Only a transient failure is
     * retried; a {@code 403} or {@code 404} ends the call at once, and the
     * reply of the last attempt is read after the loop. The 4 s bound of the
     * defaults does not count the token fetch of a second attempt or a
     * {@code 401} renewal.
     *
     * @param cohortId id of the cohort
     * @param call name of the call in log lines
     * @param attempt one attempt of the call
     * @param reader turns a reply into the answer
     * @param notAvailable answer when Cursos says the cohort is not available
     * @param attemptCap most attempts the breaker allows this call
     * @param <T> type of the reply body
     * @param <R> type of the answer
     * @return the answer
     * @throws CourseServiceUnavailableException when the call has no decision
     */
    private <T, R> R exchange(String cohortId, String call, Supplier<ResponseEntity<T>> attempt,
            ReplyReader<T, R> reader, R notAvailable, int attemptCap) {
        long startedAt = retryPolicy.now();
        for (int attempts = 1; ; attempts++) {
            ResponseEntity<T> reply = null;
            RuntimeException failed = null;
            try {
                reply = attempt.get();
            } catch (RuntimeException e) {
                failed = e;
            }
            if (failed == null) {
                return reader.read(reply, cohortId, attempts);
            }
            HttpStatusCode status = null;
            if (failed instanceof HttpStatusCodeException rejection) {
                status = rejection.getStatusCode();
                if (HttpStatus.FORBIDDEN.isSameCodeAs(status) || HttpStatus.NOT_FOUND.isSameCodeAs(status)) {
                    requireCohortNotAvailable(rejection, cohortId, call);
                    return notAvailable;
                }
            }
            Optional<Duration> delay = retryPolicy.retryDelay(failed, attempts, startedAt, attemptCap);
            if (delay.isEmpty() || !retryPolicy.pause(delay.get())) {
                throw failure(failed, status, cohortId, attempts, call);
            }
        }
    }

    /**
     * Performs one cohort lookup attempt (Task #9331).
     *
     * @param cohortId id of the cohort
     * @return the reply entity
     */
    private ResponseEntity<CourseCohortDetailResponseDto> fetchCohort(String cohortId) {
        return restClient.get()
                .uri(builder -> withOrganization(builder.path(cohortPath)).build(cohortId))
                .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON)
                .retrieve()
                .toEntity(CourseCohortDetailResponseDto.class);
    }


    /**
     * Performs one attempt, including the token interceptor's own renewal
     * after a {@code 401}.
     *
     * @param cohortId id of the cohort
     * @param userId id of the user, sent to Cursos and never logged
     * @return the reply entity
     */
    private ResponseEntity<CohortMembershipResponseDto> fetch(String cohortId, String userId) {
        return restClient.get()
                .uri(builder -> withOrganization(builder.path(membershipPath)
                        .queryParam(USER_PARAM, "{u}"))
                        .build(cohortId, userId))
                .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON)
                .retrieve()
                .toEntity(CohortMembershipResponseDto.class);
    }

    /**
     * Decides what an error status means (US-7343 T05). A {@code 403} or
     * {@code 404} carrying a Gateway problem type is the Gateway refusing the
     * call. Otherwise it is Cursos': a {@code 404} means the cohort is
     * missing or deactivated (not available), and a {@code 403} means
     * Mercado lacks the scope, because the call always names the user. The
     * decision uses the type, never the title or the detail. The two WARNs
     * (Gateway rejection, scope refusal) go through the {@link #throttle}:
     * the first of each kind is a WARN, the repeats inside the interval are
     * DEBUG (US-8067 T02).
     *
     * @param rejection the error reply, always a {@code 403} or {@code 404}
     * @param cohortId id of the cohort asked for
     * @param call name of the call in log lines
     * @throws CourseServiceUnavailableException for any rejection other than
     *         a Cursos {@code 404}
     */
    private void requireCohortNotAvailable(HttpStatusCodeException rejection, String cohortId, String call) {
        HttpStatusCode status = rejection.getStatusCode();
        Optional<String> gatewayType = GatewayProblemTypes.find(rejection.getResponseBodyAsByteArray());
        if (gatewayType.isPresent()) {
            throttle.warn(CourseWarningThrottle.Kind.GATEWAY_REJECTION,
                    "Gateway rejected the Cursos {} call: status={}, type={}, courseId={}",
                    call, status.value(), gatewayType.get(), cohortId);
            throw new CourseServiceUnavailableException(rejection);
        }
        if (HttpStatus.FORBIDDEN.isSameCodeAs(status)) {
            throttle.warn(CourseWarningThrottle.Kind.SCOPE_REFUSAL,
                    "Cursos refused the {} call: status={}, courseId={}; check that market-service holds "
                    + "the scope course.enrollment.read", call, status.value(), cohortId);
            throw new CourseServiceUnavailableException(rejection);
        }
        LOGGER.info("Cursos reports the cohort not available: status={}, courseId={}", status.value(), cohortId);
    }

    /**
     * Turns a reply into a membership. Only a {@code 200} with a body that
     * names no other cohort decides. An unrecognized status or role is
     * absent (denial) and logged once with the cohort id only: nothing taken
     * from the reply may reach a log line. An absent role is a valid "not a
     * member" and is not logged.
     *
     * @param entity the reply of Cursos
     * @param cohortId id of the cohort asked for
     * @param attempts attempts made, for the failure line
     * @return the membership
     * @throws CourseServiceUnavailableException when the reply is no decision
     */
    private CohortMembership interpret(ResponseEntity<CohortMembershipResponseDto> entity, String cohortId,
            int attempts) {
        HttpStatusCode status = entity.getStatusCode();
        CohortMembershipResponseDto body = entity.getBody();
        if (!HttpStatus.OK.isSameCodeAs(status)) {
            throw failure(new IllegalStateException("Unexpected Cursos status " + status.value()), status, cohortId,
                    attempts, MEMBERSHIP_CALL);
        }
        if (body == null) {
            throw failure(new IllegalStateException("Cursos answered without a body"), status, cohortId, attempts,
                    MEMBERSHIP_CALL);
        }
        if (body.courseCohortId() != null && !body.courseCohortId().equals(cohortId)) {
            LOGGER.warn("Cursos membership reply for a different cohort: courseId={}", cohortId);
            throw new CourseServiceUnavailableException(
                    new IllegalStateException("Cursos answered for another cohort"));
        }
        Optional<CohortStatus> cohortStatus = CohortStatus.fromWire(body.cohortStatus());
        if (body.cohortStatus() != null && cohortStatus.isEmpty()) {
            LOGGER.warn("Cursos membership reply without a recognized cohort status: courseId={}", cohortId);
        }
        Optional<MembershipRole> role = MembershipRole.fromWire(body.role());
        if (body.role() != null && role.isEmpty()) {
            LOGGER.warn("Cursos membership reply without a recognized role: courseId={}", cohortId);
        }
        return new CohortMembership(cohortStatus.orElse(null), role.orElse(null),
                Boolean.TRUE.equals(body.canRead()), body.canWrite());
    }

    /**
     * Logs a failed call and builds the exception to throw. The log line holds
     * the simple class name of the cause, the status when there is one and the
     * cohort id; the cause message and the throwable are left out because they
     * can embed the reply body.
     *
     * @param cause what went wrong; its message may embed the reply body, so
     *         only its simple class name is logged
     * @param status the status of the reply, or {@code null} when there is none
     * @param cohortId id of the cohort asked for
     * @param attempts attempts made; the only failure line of a lookup, so a
     *         retried attempt logs nothing
     * @param call name of the call in log lines
     * @return the exception that carries the cause
     */
    private static CourseServiceUnavailableException failure(Throwable cause, HttpStatusCode status,
            String cohortId, int attempts, String call) {
        String statusPart = status == null ? "" : ", status=" + status.value();
        LOGGER.warn("Cursos {} call failed: error={}{}, courseId={}, attempts={}",
                call, cause.getClass().getSimpleName(), statusPart, cohortId, attempts);
        return new CourseServiceUnavailableException(cause);
    }

    /**
     * Per-request memoization of Cursos answers (US-7362, Task #9331).
     */
    private static final class RequestMemo {

        /**
         * Memoizes a successful answer for the current HTTP request only.
         * Outside of a request, or when the answer throws, nothing is cached.
         * The cache is a plain {@code HashMap} stored as a request attribute,
         * so another request or thread never sees it.
         *
         * @param attribute request attribute holding the cache
         * @param key cache key within that attribute
         * @param remote the remote call
         * @param <T> type of the answer
         * @return the memoized or freshly fetched answer
         */
        static <T> T memoized(String attribute, String key, Supplier<T> remote) {
            RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
            if (attrs == null) {
                return remote.get();
            }
            @SuppressWarnings("unchecked")
            Map<String, T> cache = (Map<String, T>) attrs.getAttribute(attribute, RequestAttributes.SCOPE_REQUEST);
            if (cache != null && cache.containsKey(key)) {
                return cache.get(key);
            }
            T answer = remote.get();
            if (cache == null) {
                cache = new HashMap<>();
                attrs.setAttribute(attribute, cache, RequestAttributes.SCOPE_REQUEST);
            }
            cache.put(key, answer);
            return answer;
        }
    }

    /**
     * Reads the end date out of a cohort reply (Task #9331).
     */
    private static final class EndDateReader {

        /**
         * Turns a cohort reply into its end date. Only a {@code 200} with a
         * body that names no other cohort decides; a recognized status other
         * than {@code ACTIVE} is empty; a missing or non-ISO end date is
         * unavailable.
         *
         * @param entity the reply of Cursos
         * @param cohortId id of the cohort asked for
         * @param attempts attempts made, for the failure line
         * @return the end date, or empty when the cohort is not active
         * @throws CourseServiceUnavailableException when the reply is no decision
         */
        static Optional<LocalDate> read(ResponseEntity<CourseCohortDetailResponseDto> entity, String cohortId,
                int attempts) {
            CourseCohortDetailResponseDto body = requireCohortBody(entity, cohortId, attempts);
            if (!isActive(body, cohortId)) {
                return Optional.empty();
            }
            try {
                return Optional.of(LocalDate.parse(Objects.requireNonNullElse(body.endDate(), "")));
            } catch (DateTimeParseException invalid) {
                throw failure(invalid, entity.getStatusCode(), cohortId, attempts, COHORT_CALL);
            }
        }
    }

    /**
     * Checks that a cohort reply decides: a {@code 200} with a body that
     * names no other cohort (Task #9331).
     *
     * @param entity the reply of Cursos
     * @param cohortId id of the cohort asked for
     * @param attempts attempts made, for the failure line
     * @return the body of the reply
     * @throws CourseServiceUnavailableException when the reply is no decision
     */
    private static CourseCohortDetailResponseDto requireCohortBody(
            ResponseEntity<CourseCohortDetailResponseDto> entity, String cohortId, int attempts) {
        HttpStatusCode status = entity.getStatusCode();
        CourseCohortDetailResponseDto body = entity.getBody();
        if (!HttpStatus.OK.isSameCodeAs(status) || body == null) {
            throw failure(new IllegalStateException("Cursos answered without a cohort"), status, cohortId,
                    attempts, COHORT_CALL);
        }
        if (body.id() != null && !body.id().equals(cohortId)) {
            throw failure(new IllegalStateException("Cursos answered for another cohort"), status, cohortId,
                    attempts, COHORT_CALL);
        }
        return body;
    }

    /**
     * Tells whether a cohort reply is for an active cohort: a recognized
     * status other than {@code ACTIVE} is not, and is logged with the cohort
     * id only.
     *
     * @param body the body of the reply
     * @param cohortId id of the cohort asked for
     * @return {@code false} only for a recognized status other than {@code ACTIVE}
     */
    private static boolean isActive(CourseCohortDetailResponseDto body, String cohortId) {
        Optional<CohortStatus> cohortStatus = CohortStatus.fromWire(body.status());
        if (cohortStatus.isPresent() && cohortStatus.get() != CohortStatus.ACTIVE) {
            LOGGER.info("Cursos reports the cohort not active: courseId={}", cohortId);
            return false;
        }
        return true;
    }

    /**
     * Reads the reply of one successful Cursos attempt.
     *
     * @param <T> type of the reply body
     * @param <R> type of the answer
     */
    @FunctionalInterface
    private interface ReplyReader<T, R> {

        /**
         * Turns a reply into the answer.
         *
         * @param reply the reply of Cursos
         * @param cohortId id of the cohort asked for
         * @param attempts attempts made, for the failure line
         * @return the answer
         */
        R read(ResponseEntity<T> reply, String cohortId, int attempts);
    }

    /**
     * Request factory that never follows a redirect, so the bearer token
     * cannot travel to another host and a {@code 3xx} reaches the client as
     * a plain status.
     */
    private static final class NoRedirectRequestFactory extends SimpleClientHttpRequestFactory {

        /**
         * {@inheritDoc}
         */
        @Override
        protected void prepareConnection(HttpURLConnection connection, String httpMethod) throws IOException {
            super.prepareConnection(connection, httpMethod);
            connection.setInstanceFollowRedirects(false);
        }
    }
}
