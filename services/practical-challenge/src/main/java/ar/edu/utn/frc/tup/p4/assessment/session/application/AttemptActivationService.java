package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptActivationRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptActivationResponse;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningProperties;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Applies the authoritative activation the Motor computed and derives the
 * server-side lifecycle projections the Motor and the student routes read. The
 * academic start and deadline belong to the Motor; this service only records the
 * first pair it receives for a given activation identity and never moves it
 * later. It also computes, from the stored session rows and the server clock, the
 * connection truth and the technical deadlines that bound a pending attempt.
 */
@Slf4j
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.CouplingBetweenObjects", "PMD.GodClass"})
public class AttemptActivationService {

    /** Accepted clock skew for a start sent by the Motor. */
    private static final Duration MAX_START_SKEW = Duration.ofSeconds(5);

    /** Default margin between the late close of an attempt and the late window of Motor. */
    private static final Duration DEFAULT_LATE_CLOSE_MARGIN = Duration.ofMinutes(10);

    /** Default longest late window: Motor's default abandonment cutoff. */
    private static final Duration DEFAULT_MAX_LATE_WINDOW = Duration.ofHours(48);

    /** Problem extension that tells the caller whether it may retry the same identity. */
    private static final String RETRYABLE = "retryable";

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /** Sessions and their connection state. */
    private final SessionStore sessions;

    /** Shared heartbeat cutoff. */
    private final SessionLivenessService liveness;

    /** Close of the attempts. */
    private final AttemptClosePort closes;

    /** Module configuration, source of the heartbeat interval and token TTL. */
    private final AssessmentProperties properties;

    /** Provisioning configuration, source of the two-minute preparation limit. */
    private final AttemptProvisioningProperties provisioningProperties;

    /** Server time source of every decision. */
    private final Clock clock;

    /** Organization guard, optional only in isolated unit tests. */
    private OrganizationAccess organizationAccess;

    /** How long before the late window of Motor a desktop attempt with {@code MARK_LATE} closes. */
    private Duration lateCloseMargin = DEFAULT_LATE_CLOSE_MARGIN;

    /** The longest late window granted after the academic deadline, whatever Motor's abandonment setting. */
    private Duration maxLateWindow = DEFAULT_MAX_LATE_WINDOW;

    /** Whether a connected desktop must also have said it is ready to clone before it activates. */
    private boolean requireDesktopReady;

    /**
     * Creates the service.
     * @param attemptRepository attempts
     * @param sessionStore sessions
     * @param livenessService shared heartbeat rule
     * @param closePort close of the attempts
     * @param assessmentProperties module configuration
     * @param provisioningSettings provisioning configuration
     * @param timeSource server time source
     */
    public AttemptActivationService(AttemptJpaRepository attemptRepository, SessionStore sessionStore,
            SessionLivenessService livenessService, AttemptClosePort closePort,
            AssessmentProperties assessmentProperties, AttemptProvisioningProperties provisioningSettings,
            Clock timeSource) {
        this.attempts = attemptRepository;
        this.sessions = sessionStore;
        this.liveness = livenessService;
        this.closes = closePort;
        this.properties = assessmentProperties;
        this.provisioningProperties = provisioningSettings;
        this.clock = timeSource;
    }

    /**
     * Wires the organization ownership policy without changing direct service tests.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Wires how long before the late window of Motor a desktop attempt with {@code MARK_LATE} closes, so the
     * delivery reaches Motor while its attempt is still open.
     * @param margin a positive duration
     */
    @Autowired
    public void setLateCloseMargin(
            @Value("${app.assessment.deadline-freeze.late-close-margin:PT10M}") Duration margin) {
        if (margin == null || margin.isNegative() || margin.isZero()) {
            throw new IllegalArgumentException(
                    "app.assessment.deadline-freeze.late-close-margin must be a positive duration");
        }
        this.lateCloseMargin = margin;
    }

    /**
     * Wires the longest late window a desktop attempt with {@code MARK_LATE} gets after its academic deadline,
     * so a long abandonment setting in Motor cannot silently keep an attempt open for days.
     * @param window a positive duration
     */
    @Autowired
    public void setMaxLateWindow(
            @Value("${app.assessment.deadline-freeze.max-late-window:PT48H}") Duration window) {
        if (window == null || window.isNegative() || window.isZero()) {
            throw new IllegalArgumentException(
                    "app.assessment.deadline-freeze.max-late-window must be a positive duration");
        }
        this.maxLateWindow = window;
    }

    /**
     * Wires whether a desktop must also say it is ready (images and workspace prepared) before
     * the attempt activates. On by default; it only matters for attempts that asked for activation
     * (the Engine's asynchronous opening). False goes back to activating once connected.
     * @param required whether the readiness signal is required
     */
    @Autowired
    public void setRequireDesktopReady(
            @Value("${app.assessment.activation.require-desktop-ready:true}") boolean required) {
        this.requireDesktopReady = required;
    }

    /**
     * Tells whether the desktop of an attempt may activate it: connected and, when the readiness
     * signal is required, ready to clone. It is also what the Motor reads as the connected desktop,
     * so the Motor waits without reserving while the app still downloads its images.
     * @param connection the connection truth of the attempt
     * @return true when the desktop can take the activation now
     */
    public boolean desktopActivatable(AttemptConnectionState connection) {
        return connection.connected() && (!requireDesktopReady || connection.desktopReady());
    }

    /**
     * Applies an activation exactly once. Both signals are re-checked under the
     * attempt row lock, so a READY read that went stale cannot activate, and a
     * connected session that was replaced cannot activate from the old identity.
     * @param attemptId the attempt of the path
     * @param request the activation computed by the Motor
     * @return the applied activation, or the first one on an idempotent replay
     * @throws ActivationRefused when the attempt cannot be activated now
     * @throws AttemptNotFoundException when the attempt does not exist
     */
    @Transactional
    public AttemptActivationResponse activate(String attemptId, AttemptActivationRequest request) {
        requireRequest(request);
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        requireOrganization(attempt);
        Instant now = clock.instant();
        requireIdentity(attempt, request);
        if (attempt.isTechnicallyAborted()) {
            throw ActivationRefused.aborted(attempt);
        }
        if (closes.closeOf(attempt).isPresent()) {
            throw ActivationRefused.aborted(attempt);
        }
        if (attempt.isActivated()) {
            requireSameActivation(attempt, request);
            return activationResponse(attempt, true);
        }
        if (!attempt.isWorkspaceReady()) {
            throw ActivationRefused.notReady(attempt, ProvisioningStatus.PROVISIONING);
        }
        Optional<AssessmentSessionEntity> active = sessions.lockActive(attemptId);
        AttemptConnectionState connection = connectionOf(active, now);
        if (desktopRequired(attempt)) {
            requireConnected(attempt, request, connection);
        }
        requireDeadline(attempt, request, now);
        attempt.applyActivation(request.activationKey(), request.startedAt(), now, request.deadline(),
                connection.sessionId());
        if (request.onTimeLimit() != null && AttemptEntity.knownTimeLimitPolicy(request.onTimeLimit()) == null) {
            log.warn("Attempt {} received an unknown time-limit policy: it closes at its deadline", attemptId);
        }
        attempt.recordTimeLimitPolicy(request.onTimeLimit(), request.lateUntil(), lateCloseMargin, maxLateWindow);
        attempts.saveAndFlush(attempt);
        active.ifPresent(session -> {
            session.recordActivationDeadline(attempt.effectiveCloseAt());
            sessions.update(session);
        });
        return activationResponse(attempt, false);
    }

    /**
     * Reads the connection truth of an attempt with the service clock.
     * @param attemptId the attempt
     * @return the derived connection state
     */
    @Transactional(readOnly = true)
    public AttemptConnectionState connectionOf(String attemptId) {
        return connectionOf(attemptId, clock.instant());
    }

    /**
     * Reads the connection truth of an attempt at the given instant.
     * @param attemptId the attempt
     * @param now the server instant of the read
     * @return the derived connection state
     */
    @Transactional(readOnly = true)
    public AttemptConnectionState connectionOf(String attemptId, Instant now) {
        return connectionOf(sessions.activeOf(attemptId), now);
    }

    /**
     * Reads the connection truth from an already loaded active session.
     * @param active the active session, empty when there is none
     * @param now the server instant of the read
     * @return the derived connection state
     */
    public AttemptConnectionState connectionOf(Optional<AssessmentSessionEntity> active, Instant now) {
        return AttemptConnectionState.evaluate(active, now,
                properties.session().heartbeatIntervalSec(), liveness.threshold(now));
    }

    /**
     * Tells whether the attempt needs a connected desktop to activate.
     * @param attempt the attempt
     * @return true for an opted-in workspace attempt, false for inline/browser (VPCR included)
     */
    public boolean desktopRequired(AttemptEntity attempt) {
        return attempt.requiresActivation() && !attempt.solvedInBrowser();
    }

    /**
     * Tells whether the data plane of the attempt is open.
     * @param attempt the attempt
     * @param closed whether the attempt is already closed
     * @return true only when the workspace is READY, nothing closed/aborted it and activation applies
     */
    public boolean dataPlaneAllowed(AttemptEntity attempt, boolean closed) {
        return attempt.isWorkspaceReady() && !closed && !attempt.isTechnicallyAborted()
                && (attempt.isActivated() || !attempt.requiresActivation());
    }

    /**
     * Gives the activation state exposed on the wire.
     * @param attempt the attempt
     * @return ABORTED, ACTIVE, NOT_REQUIRED or PENDING
     */
    public String activationState(AttemptEntity attempt) {
        if (attempt.isTechnicallyAborted()) {
            return AttemptTechnicalAbortService.STATE_ABORTED;
        }
        if (attempt.isActivated()) {
            return "ACTIVE";
        }
        return attempt.requiresActivation() ? "PENDING" : "NOT_REQUIRED";
    }

    /**
     * Gives the authoritative READY instant, when the workspace is READY.
     * @param attempt the attempt
     * @return the instant the row became READY, or null
     */
    public Instant workspaceReadyAt(AttemptEntity attempt) {
        return attempt.isWorkspaceReady() ? attempt.getProvisioningUpdatedAt() : null;
    }

    /**
     * Gives the two-minute preparation limit while the workspace is being prepared.
     * @param attempt the attempt
     * @return the limit, or null once the preparation ended
     */
    public Instant preparationDeadlineAt(AttemptEntity attempt) {
        if (attempt.getProvisioningStatus() == null
                || attempt.getProvisioningStatus() != ProvisioningStatus.PROVISIONING) {
            return null;
        }
        return attempt.getCreationDatetime().plus(provisioningProperties.getMaxPreparation());
    }

    /**
     * Gives the next technical instant that bounds a pending attempt: the earlier
     * of the preparation limit and the absolute deadline while PROVISIONING, the
     * earlier of the absolute deadline and the existing session credential TTL
     * while waiting for the desktop, and null once activated.
     * @param attempt the attempt
     * @return the technical bound, or null when there is none
     */
    public Instant technicalDeadlineAt(AttemptEntity attempt) {
        if (attempt.isActivated() || attempt.isTechnicallyAborted()) {
            return null;
        }
        if (attempt.getProvisioningStatus() == ProvisioningStatus.PROVISIONING) {
            return earlier(preparationDeadlineAt(attempt), attempt.getAbsoluteDeadline());
        }
        if (attempt.isWorkspaceReady() && attempt.requiresActivation()) {
            Instant ready = workspaceReadyAt(attempt);
            Instant waitLimit = ready == null ? null : ready.plus(properties.session().tokenTtl());
            return earlier(waitLimit, attempt.getAbsoluteDeadline());
        }
        return null;
    }

    private static Instant earlier(Instant first, Instant second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return first.isBefore(second) ? first : second;
    }

    private void requireConnected(AttemptEntity attempt, AttemptActivationRequest request,
            AttemptConnectionState connection) {
        if (!connection.connected()) {
            throw ActivationRefused.desktopNotConnected(attempt, connection);
        }
        if (!desktopActivatable(connection)) {
            // Connected but still preparing: the same retryable refusal, so the Motor waits as it does
            // for a desktop that is not connected yet.
            throw ActivationRefused.desktopNotReady(attempt, connection);
        }
        if (request.desktopSessionId() != null && !request.desktopSessionId().isBlank()
                && !Objects.equals(request.desktopSessionId(), connection.sessionId())) {
            throw ActivationRefused.desktopSessionChanged(attempt, connection);
        }
    }

    private void requireDeadline(AttemptEntity attempt, AttemptActivationRequest request, Instant now) {
        if (request.startedAt().isAfter(now.plus(MAX_START_SKEW))) {
            throw ActivationRefused.invalid("started_at", "started_at cannot be in the future");
        }
        if (request.deadline() != null && !request.deadline().isAfter(request.startedAt())) {
            throw ActivationRefused.invalid("deadline", "deadline must be later than started_at");
        }
        Instant absolute = attempt.getAbsoluteDeadline();
        if (absolute != null && !now.isBefore(absolute)) {
            throw ActivationRefused.deadlinePassed(attempt, absolute);
        }
        if (request.deadline() != null) {
            Instant lateClose = AttemptEntity.lateCloseAtFor(attempt, request.deadline(), request.onTimeLimit(),
                    request.lateUntil(), lateCloseMargin, maxLateWindow);
            Instant close = lateClose != null ? lateClose : request.deadline();
            if (!now.isBefore(close)) {
                throw ActivationRefused.deadlinePassed(attempt, close);
            }
        }
    }

    private static void requireIdentity(AttemptEntity attempt, AttemptActivationRequest request) {
        boolean sameAttempt = Objects.equals(attempt.getId(), request.attemptId());
        boolean sameStudent = request.studentId() == null
                || Objects.equals(attempt.getStudentId(), request.studentId());
        // The course to match is the one the Motor opened the attempt with: Practical returned it as
        // requested_course_id and the Motor activates with exactly that value. The course of the challenge is another
        // datum (the catalog course it was authored for), so it is only the reference for an attempt that kept none.
        String courseId = isBlank(attempt.getRequestedCourseId())
                ? attempt.getPracticalChallenge().getCourseId() : attempt.getRequestedCourseId();
        boolean sameCourse = request.courseId() == null || Objects.equals(courseId, request.courseId());
        if (!sameAttempt || !sameStudent || !sameCourse) {
            throw ActivationRefused.conflict(attempt, "The activation identity does not match the attempt");
        }
    }

    private static void requireSameActivation(AttemptEntity attempt, AttemptActivationRequest request) {
        boolean sameKey = Objects.equals(attempt.getActivationKey(), request.activationKey());
        boolean sameStart = Objects.equals(attempt.getActivationStartedAt(), request.startedAt());
        boolean sameDeadline = Objects.equals(attempt.getActivationDeadline(), request.deadline());
        if (!sameKey || !sameStart || !sameDeadline) {
            throw ActivationRefused.conflict(attempt,
                    "The attempt is already activated with a different activation identity");
        }
    }

    private static void requireRequest(AttemptActivationRequest request) {
        if (request == null || isBlank(request.attemptId())
                || request.startedAt() == null || isBlank(request.activationKey())) {
            throw ActivationRefused.invalid("activation", "attempt_id, started_at and activation_key are required");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private void requireOrganization(AttemptEntity attempt) {
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
    }

    private AttemptActivationResponse activationResponse(AttemptEntity attempt, boolean alreadyActivated) {
        return new AttemptActivationResponse(attempt.getId(), AttemptActivationResponse.ACTIVATED,
                attempt.getActivationKey(), attempt.getActivationStartedAt(), attempt.getActivatedAt(),
                attempt.getActivationDeadline(), alreadyActivated, dataPlaneAllowed(attempt, false),
                attempt.getDesktopSessionId());
    }

    /**
     * A refusal of an activation, carrying the problem code, its retryability and
     * the bounded extensions the Motor reconciles from.
     */
    @Getter
    public static class ActivationRefused extends RuntimeException {

        /** Serial version identifier for the exception serialization. */
        private static final long serialVersionUID = 1L;

        /** Seconds the Motor must wait before retrying a not-ready activation. */
        private static final int RETRY_AFTER_SECONDS = 3;

        /** HTTP status of the refusal. */
        private final HttpStatus status;

        /** Stable problem code. */
        private final PracticalErrorCode code;

        /** Whether the caller should retry the same identity later. */
        private final boolean retryable;

        /** Bounded problem extensions. */
        private final Map<String, Object> extensions;

        ActivationRefused(HttpStatus nextStatus, PracticalErrorCode nextCode, boolean mayRetry, String detail,
                Map<String, Object> nextExtensions) {
            super(detail);
            this.status = nextStatus;
            this.code = nextCode;
            this.retryable = mayRetry;
            this.extensions = Collections.unmodifiableMap(new LinkedHashMap<>(nextExtensions));
        }

        static ActivationRefused invalid(String field, String detail) {
            Map<String, Object> extensions = new LinkedHashMap<>();
            extensions.put(RETRYABLE, false);
            extensions.put("field", field);
            return new ActivationRefused(HttpStatus.UNPROCESSABLE_ENTITY,
                    PracticalErrorCode.VALIDATION_INVALID_VALUE, false, detail, extensions);
        }

        static ActivationRefused conflict(AttemptEntity attempt, String detail) {
            Map<String, Object> extensions = activationExtensions(attempt);
            extensions.put(RETRYABLE, false);
            return new ActivationRefused(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_ALREADY_ACTIVATED, false, detail, extensions);
        }

        static ActivationRefused aborted(AttemptEntity attempt) {
            Map<String, Object> extensions = new LinkedHashMap<>();
            extensions.put(RETRYABLE, false);
            extensions.put("technical_abort_reason", attempt.getTechnicalAbortReason());
            extensions.put("technical_aborted_at", attempt.getTechnicalAbortedAt());
            extensions.put("cleanup_state", attempt.getCleanupState());
            extensions.put("cleanup_reason", attempt.getCleanupReason());
            return new ActivationRefused(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_ATTEMPT_TECHNICALLY_ABORTED, false,
                    "The attempt was technically aborted", extensions);
        }

        static ActivationRefused notReady(AttemptEntity attempt, ProvisioningStatus status) {
            Map<String, Object> extensions = new LinkedHashMap<>();
            extensions.put(RETRYABLE, true);
            extensions.put("workspace_status", status.name());
            extensions.put("retry_after_seconds", RETRY_AFTER_SECONDS);
            return new ActivationRefused(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_ACTIVATION_PENDING, true,
                    "The student workspace is not READY yet", extensions);
        }

        static ActivationRefused desktopNotConnected(AttemptEntity attempt, AttemptConnectionState connection) {
            Map<String, Object> extensions = new LinkedHashMap<>();
            extensions.put(RETRYABLE, true);
            extensions.put("desktop_connection", connection.state());
            extensions.put("desktop_session_id", connection.sessionId());
            return new ActivationRefused(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_DESKTOP_NOT_CONNECTED, true,
                    "No authenticated desktop is currently connected", extensions);
        }

        static ActivationRefused desktopNotReady(AttemptEntity attempt, AttemptConnectionState connection) {
            Map<String, Object> extensions = new LinkedHashMap<>();
            extensions.put(RETRYABLE, true);
            extensions.put("desktop_connection", connection.state());
            extensions.put("desktop_session_id", connection.sessionId());
            extensions.put("desktop_ready", false);
            return new ActivationRefused(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_DESKTOP_NOT_CONNECTED, true,
                    "The connected desktop has not finished preparing yet", extensions);
        }

        static ActivationRefused desktopSessionChanged(AttemptEntity attempt, AttemptConnectionState connection) {
            Map<String, Object> extensions = new LinkedHashMap<>();
            extensions.put(RETRYABLE, true);
            extensions.put("desktop_connection", connection.state());
            extensions.put("desktop_session_id", connection.sessionId());
            return new ActivationRefused(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_DESKTOP_SESSION_CHANGED, true,
                    "The connected desktop session changed before activation", extensions);
        }

        static ActivationRefused deadlinePassed(AttemptEntity attempt, Instant deadline) {
            Map<String, Object> extensions = new LinkedHashMap<>();
            extensions.put(RETRYABLE, false);
            extensions.put("deadline", deadline);
            return new ActivationRefused(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_ACTIVATION_DEADLINE_PASSED, false,
                    "The absolute deadline passed before activation", extensions);
        }

        private static Map<String, Object> activationExtensions(AttemptEntity attempt) {
            Map<String, Object> extensions = new LinkedHashMap<>();
            extensions.put("activation_key", attempt.getActivationKey());
            extensions.put("activated_at", attempt.getActivatedAt());
            extensions.put("started_at", attempt.getActivationStartedAt());
            extensions.put("deadline", attempt.getActivationDeadline());
            return extensions;
        }
    }
}
