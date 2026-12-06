package ar.edu.utn.frc.tup.p4.attempts.integration;

import ar.edu.utn.frc.tup.p4.attempts.integration.dto.AttemptEligibility;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptAvailabilityWindow;
import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.integration.administration.ParameterCatalog;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ChallengeReservationClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationInput;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalAttemptProvisioningClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalAttemptStatusClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalWorkspaceStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptAbortRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptAbortResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.RoadmapOpeningClients;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapChallengeWindow;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapEligibilityResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapIneligibilityReason;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapNodeParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapStudentException;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** Translates attempt opening calls to shared Gateway and content clients. */
@Component
// GodClass: one adapter per capability keeps the Gateway translation in a single place.
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public final class GatewayAttemptOpeningOperations implements AttemptOpeningOperations {
    /** Roadmap opening transport: node eligibility and challenge window. */
    private final RoadmapOpeningClients roadmap;
    /** Accounting reservation transport. */
    private final ChallengeReservationClient reservations;
    /** Tema 05 workspace creation transport. */
    private final PracticalAttemptProvisioningClient practicalProvisioning;
    /** Tema 05 authoritative workspace check. */
    private final PracticalAttemptStatusClient practicalStatus;
    /** Tema 05 read-only Git eligibility preflight. */
    private final GatewayPracticalChallengeClient practicalChallenge;
    /** Tema 04 transport with private response records. */
    private final GatewayTheoreticalChallengeClient theoretical;
    /** Maximum pause between status verification polls. */
    private static final long MAX_PROVISIONING_RETRY_DELAY_MS = 5_000L;
    /** Highest exponent applied to the retry delay: enough for any base to reach the cap, and
     *  low enough that {@code delay << exponent} cannot overflow. */
    private static final int MAX_BACKOFF_EXPONENT = 20;
    /** Maximum status verification polling attempts. */
    private final int provisioningMaxAttempts;
    /** Delay between status verification polling attempts in milliseconds. */
    private final long provisioningRetryDelayMs;

    /** Default deadline in hours for theoretical manual correction. */
    public static final int DEFAULT_THEORETICAL_DEADLINE_HOURS = 72;

    /** Attempt types the Motor accepts from the Roadmap gate. */
    private static final Map<String, AttemptType> REPORTED_TYPES = Map.of(
            "NORMAL", AttemptType.NORMAL,
            "LIVES", AttemptType.LIVES,
            "LLM", AttemptType.LLM,
            "EXAM", AttemptType.EXAM);

    /** Dynamic theoretical correction deadline source, injected optionally through its setter. */
    private AttemptExpirationProperties expirationProperties;

    /** Technical workspace deadline sent to Tema 05 when the attempt has none (G09-HU39). */
    private final Duration workspaceDeadline;

    /** Clock used for the technical workspace deadline, injectable for tests. */
    private Clock clock = Clock.systemUTC();

    /**
     * Creates the adapter from shared external clients with retry and expiration configuration.
     *
     * @param roadmapClients Roadmap eligibility and challenge-window transports
     * @param reservationClient Accounting reservation transport
     * @param provisioningClient Tema 05 creation transport
     * @param statusClient Tema 05 status transport
     * @param challengeClient Tema 05 Git eligibility transport
     * @param theoreticalClient Tema 04 transport
     * @param provisioningProperties practical provisioning retry properties
     */
    @Autowired
    public GatewayAttemptOpeningOperations(
            RoadmapOpeningClients roadmapClients,
            ChallengeReservationClient reservationClient,
            PracticalAttemptProvisioningClient provisioningClient,
            PracticalAttemptStatusClient statusClient,
            GatewayPracticalChallengeClient challengeClient,
            GatewayTheoreticalChallengeClient theoreticalClient,
            @Autowired(required = false) PracticalProvisioningProperties provisioningProperties) {
        roadmap = roadmapClients;
        reservations = reservationClient;
        practicalProvisioning = provisioningClient;
        practicalStatus = statusClient;
        practicalChallenge = challengeClient;
        theoretical = theoreticalClient;
        PracticalProvisioningProperties props = provisioningProperties != null
                ? provisioningProperties
                : new PracticalProvisioningProperties(1, 0,
                        PracticalProvisioningProperties.DEFAULT_WORKSPACE_DEADLINE_HOURS);
        provisioningMaxAttempts = props.getMaxAttempts();
        provisioningRetryDelayMs = props.getRetryDelayMs();
        workspaceDeadline = Duration.ofHours(props.getWorkspaceDeadlineHours());
    }

    /** Sets the optional expiration deadline properties; an absent slice falls back to the default.
     * @param configuredExpirationProperties expiration deadline properties
     */
    @Autowired(required = false)
    public void setExpirationProperties(AttemptExpirationProperties configuredExpirationProperties) {
        this.expirationProperties = configuredExpirationProperties;
    }

    /** Sets the application clock used for the technical workspace deadline.
     * @param configuredClock application clock
     */
    @Autowired(required = false)
    public void setClock(Clock configuredClock) {
        if (configuredClock != null) {
            this.clock = configuredClock;
        }
    }

    @Override
    public AttemptEligibility checkEligibility(UUID studentId, UUID courseId, UUID nodeId) {
        return eligibility(roadmap.eligibility().check(studentId, courseId, nodeId));
    }

    @Override
    public AttemptEligibility previewEligibility(UUID studentId, UUID courseId, UUID nodeId) {
        return eligibility(roadmap.eligibility().checkPreview(studentId, courseId, nodeId));
    }

    private static AttemptEligibility eligibility(RoadmapEligibilityResponse response) {
        return new AttemptEligibility(response.eligible(), response.reason(), response.isMandatory(),
                reportedAttemptType(response.attemptType()),
                reportedNodeParameters(response.customParameters()), response.isExam(),
                response.ineligibilityReason() == RoadmapIneligibilityReason.DATE_RESTRICTED,
                response.aiAllowed(), response.courseSectionId(), response.aiPolicy(),
                studentExceptionUntil(response));
    }

    /** Translates the closing instant of a student exception (teacher reopening), if any.
     * Only an exception that carries {@code available_until} sets it: the gate then reports that
     * instant as {@code effective_until}, which replaces the cohort closing for this student. An
     * exception that only grants retries leaves the cohort window and the version due date in charge.
     * Its retries replace the node's total allowed attempts (they do not add to it); the gate always
     * sends them in {@code custom_parameters.allowed_retries}, and they stay capped by the cohort
     * PAR-13 ceiling in the opening: an exception never exceeds that ceiling.
     * @param response gate decision
     * @return closing instant of the student exception, or null when it does not set one
     */
    private static Instant studentExceptionUntil(RoadmapEligibilityResponse response) {
        RoadmapStudentException exception = response.studentException();
        if (exception == null || exception.availableUntil() == null) {
            return null;
        }
        return response.effectiveUntil() != null ? response.effectiveUntil() : exception.availableUntil();
    }

    /** Translates the node parameters Roadmap reports for the node (#302).
     * They are server-to-server data like the mandatory flag and the attempt type: the
     * node context decides, never the student's request body. A gate that stays silent
     * leaves the pinned challenge version in charge of every parameter.
     * @param reported wire value of {@code custom_parameters}, or null
     * @return reported parameters, or null when there is nothing usable to adopt
     */
    private static NodeCustomParameters reportedNodeParameters(RoadmapNodeParameters reported) {
        if (reported == null) {
            return null;
        }
        return new NodeCustomParameters(reported.timeLimitMinutes(), reported.allowedRetries(),
                reported.allowedItemTypes(), Boolean.TRUE.equals(reported.isExam()), reported.difficulty(),
                reported.usesAi(), reported.aiRoles(), reported.itemsAllowed());
    }

    /** Translates the attempt type Roadmap reports for the node.
     * The gate is authoritative about the type (issue #323): only a value the Motor
     * recognizes reaches the opening, so a gate that stays silent or drifts leaves
     * the requested type in charge.
     * @param reported wire value of {@code attempt_type}, or null
     * @return reported type, or null when there is nothing usable to adopt
     */
    private static AttemptType reportedAttemptType(String reported) {
        return reported == null ? null : REPORTED_TYPES.get(reported);
    }

    /** Translates the challenge window Roadmap resolved for the cohort (#269).
     * An absent bound stays null, which keeps that side of the window open.
     * @param courseId course cohort that owns the node
     * @param challengeId challenge attached to the node
     * @param nodeId Roadmap node being opened
     * @return resolved window
     */
    @Override
    public AttemptAvailabilityWindow availabilityWindow(UUID courseId, UUID challengeId, UUID nodeId) {
        RoadmapChallengeWindow window = roadmap.window().window(courseId, challengeId, nodeId);
        return new AttemptAvailabilityWindow(instantOf(window.from()), instantOf(window.until()));
    }

    @Override
    public void requireStudentGitEligibility(UUID studentId, UUID courseId, UUID challengeId,
            UUID organizationId) {
        practicalChallenge.requireStudentGitIdentity(studentId, courseId, challengeId, organizationId);
    }

    private static Instant instantOf(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    @Override
    public boolean theoreticalContentExists(UUID challengeId, UUID organizationId) {
        return theoretical.contentExists(challengeId, organizationId);
    }

    @Override
    public ReservationOutcome reserve(AttemptProvisioningContext context) {
        return reserve(context, null);
    }

    @Override
    public ReservationOutcome reserve(AttemptProvisioningContext context,
            List<UUID> pinnedItemInstanceIds) {
        return reservations.reserve(reservationInput(context), pinnedItemInstanceIds);
    }

    @Override
    public ReservationOutcome reserve(AttemptProvisioningContext context,
            List<UUID> pinnedItemInstanceIds, Integer reservationGeneration) {
        return reservations.reserve(reservationInput(context), pinnedItemInstanceIds, reservationGeneration);
    }

    @Override
    public ChallengeReservationClient.ReservationRelease releasePractical(
            AttemptProvisioningContext context, int reservationGeneration, UUID releaseKey) {
        return reservations.release(reservationInput(context), reservationGeneration, releaseKey);
    }

    private static ReservationInput reservationInput(AttemptProvisioningContext context) {
        return new ReservationInput(context.attemptId(), context.studentId(), context.courseId(),
                context.category(), context.challengeType(), context.lifeAtStake(),
                context.itemReservationPolicy(), context.isExam(), context.organizationId());
    }

    @Override
    public void provision(AttemptProvisioningContext context) {
        if (context.challengeType() == ChallengeType.THEORETICAL) {
            Instant deadline = context.deadline() == null
                    ? null
                    : context.deadline().truncatedTo(ChronoUnit.MICROS);
            TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                    context.attemptId(), context.challengeId(), context.studentId().toString(), deadline,
                    theoreticalDeadlineHours(context.organizationId()),
                    context.onTimeLimit() == null ? null : context.onTimeLimit().name());
            theoretical.provision(request, context.organizationId());
            theoretical.verify(request, context.organizationId());
            return;
        }
        provisionPractical(context);
    }

    private int theoreticalDeadlineHours(UUID organizationId) {
        return expirationProperties == null
                ? DEFAULT_THEORETICAL_DEADLINE_HOURS
                : Math.toIntExact(expirationProperties.getTheoreticalDeadline(organizationId).toHours());
    }

    @Override
    public PracticalWorkspaceStatus provisionPracticalAsync(AttemptProvisioningContext context) {
        PracticalAttemptCreationRequest request = practicalRequest(context, null, true, context.deadline());
        createToleratingUnavailableOrConflict(request, true, context.organizationId());
        return practicalStatus.read(request, context.organizationId());
    }

    @Override
    public PracticalWorkspaceStatus practicalProvisioningStatus(AttemptProvisioningContext context) {
        return practicalStatus.read(practicalRequest(context, null, true, null), context.organizationId());
    }

    @Override
    public PracticalAttemptActivationResponse activatePractical(AttemptProvisioningContext context,
            UUID activationKey, Instant startedAt, Instant deadline, String desktopSessionId) {
        String onTimeLimit = context.onTimeLimit() == null ? null : context.onTimeLimit().name();
        return practicalStatus.activate(new PracticalAttemptActivationRequest(
                context.attemptId(), context.studentId(), context.courseId(), desktopSessionId,
                startedAt, deadline, activationKey, onTimeLimit, lateUntil(context, deadline)),
                context.organizationId());
    }

    /**
     * Gives until when Tema 05 must keep a MARK_LATE attempt open: its deadline plus the abandonment cutoff
     * after which the expiration sweep closes a late attempt that was never delivered.
     *
     * @param context opening context with the effective time-limit action
     * @param deadline academic deadline of the attempt, or null when unlimited
     * @return the end of the late window, or null without MARK_LATE or a deadline
     */
    private Instant lateUntil(AttemptProvisioningContext context, Instant deadline) {
        if (context.onTimeLimit() != TimeLimitAction.MARK_LATE || deadline == null) {
            return null;
        }
        Duration abandoned = expirationProperties == null
                ? Duration.ofHours(ParameterCatalog.ABANDONED_DEADLINE_HOURS_DEFAULT)
                : expirationProperties.getAbandonedDeadline(context.organizationId());
        return deadline.plus(abandoned).truncatedTo(ChronoUnit.MICROS);
    }

    @Override
    public PracticalAttemptAbortResponse abortPractical(
            AttemptProvisioningContext context, UUID abortKey, String reason, String detail) {
        return practicalStatus.abort(new PracticalAttemptAbortRequest(
                context.attemptId(), abortKey, reason, detail), context.organizationId());
    }

    private void provisionPractical(AttemptProvisioningContext context) {
        PracticalAttemptCreationRequest request = practicalRequest(
                context, resolveWorkspaceDeadline(context), false, null);
        createToleratingUnavailableOrConflict(request, false, context.organizationId());
        verifyPracticalWorkspace(request, context.organizationId());
    }

    private PracticalAttemptCreationRequest practicalRequest(AttemptProvisioningContext context, Instant deadline,
            boolean activationRequired, Instant absoluteDeadline) {
        return new PracticalAttemptCreationRequest(
                context.attemptId(), context.challengeId(), context.studentId(), context.courseId(),
                context.courseId(), deadline, Boolean.TRUE.equals(context.llmAllowed()), context.gradingMode(),
                context.publicationId(), context.aiRoles(), context.courseSectionId(), activationRequired,
                absoluteDeadline, context.aiPolicy(), context.attemptMode());
    }

    private PracticalAttemptProvisioningException createToleratingUnavailableOrConflict(
            PracticalAttemptCreationRequest request, boolean respondAsync, UUID organizationId) {
        try {
            practicalProvisioning.create(request, respondAsync, organizationId);
            return null;
        } catch (PracticalAttemptProblemException exception) {
            if (!exception.isAmbiguousOutcome()) {
                throw exception;
            }
            return exception;
        } catch (PracticalAttemptProvisioningException exception) {
            if (!exception.isAmbiguousOutcome()) {
                throw exception;
            }
            return null;
        }
    }

    /** Resolves the Tema 05 workspace deadline.
     * Catalogo agnostico (G09-HU39): Tema 05 requires a future deadline, so an
     * attempt without one carries a technical fallback. The motor attempt
     * itself stays unlimited; only the workspace request is bounded.
     * @param context provisioning context
     * @return effective deadline, never null
     */
    private Instant resolveWorkspaceDeadline(AttemptProvisioningContext context) {
        if (context.deadline() != null) {
            return context.deadline();
        }
        return clock.instant().plus(workspaceDeadline);
    }

    private void verifyPracticalWorkspace(PracticalAttemptCreationRequest request, UUID organizationId) {
        PracticalAttemptProvisioningException lastException = null;
        for (int attempt = 0; attempt < provisioningMaxAttempts; attempt++) {
            lastException = tryVerifyStatus(request, organizationId);
            if (lastException == null) {
                return;
            }
            if (attempt < provisioningMaxAttempts - 1) {
                sleepBeforeRetry(attempt);
            }
        }
        if (lastException != null) {
            // Status is authoritative after an ambiguous create response. Return its retryable
            // state so callers can keep the saved attempt and ask again later.
            throw lastException;
        }
    }

    private PracticalAttemptProvisioningException tryVerifyStatus(
            PracticalAttemptCreationRequest request, UUID organizationId) {
        try {
            practicalStatus.verify(request, organizationId);
            return null;
        } catch (PracticalAttemptProvisioningException exception) {
            // A terminal failure must escape at once: letting its 503 into the retry loop
            // would keep polling a workspace the provider already gave up on and could
            // lose the terminal flag that drives cancellation.
            if (exception.closesProvisioning() || exception.getStatus() != HttpStatus.SERVICE_UNAVAILABLE) {
                throw exception;
            }
            return exception;
        }
    }

    private void sleepBeforeRetry(int retryIndex) {
        if (provisioningRetryDelayMs <= 0) {
            return;
        }
        int exponent = Math.min(retryIndex, MAX_BACKOFF_EXPONENT);
        long delay = Math.min(MAX_PROVISIONING_RETRY_DELAY_MS,
                provisioningRetryDelayMs > (MAX_PROVISIONING_RETRY_DELAY_MS >> exponent)
                        ? MAX_PROVISIONING_RETRY_DELAY_MS
                        : provisioningRetryDelayMs << exponent);
        try {
            Thread.sleep(delay);
        } catch (InterruptedException interruptedException) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                    "Interrupted while waiting for practical attempt workspace", interruptedException);
        }
    }
}
