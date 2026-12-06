package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.ExternalId;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionResponseDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionRequestEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionInProgressException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalHoldRejectedException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotOpenException;
import ar.edu.utn.frc.tup.p4.exceptions.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.goals.GoalContributionCalculation;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRequestRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.GoalContributionService;
import ar.edu.utn.frc.tup.p4.services.RequestFingerprintService;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementation of {@link GoalContributionService} (US-9473 T03). Like
 * {@code PurchaseOrderServiceImpl}, it checks idempotency and calls Cursos
 * with no active transaction, then writes everything in one transaction
 * opened by {@link #transactionTemplate}: the goal row lock, the
 * contribution, the outbox command, the commitment and the idempotency
 * record. It is not {@code @Transactional}, so a lost race on the
 * idempotency unique constraint is re-read after the rollback.
 */
@Service
@RequiredArgsConstructor
public class GoalContributionServiceImpl implements GoalContributionService {

    /**
     * Accounting order type of a collective goal's holds (Q-026 #1).
     */
    static final String ORDER_TYPE = "COLLECTIVE_PURCHASE";

    /**
     * Operation named by the idempotency conflict's {@code detail}.
     */
    static final String CONFLICTING_OPERATION = "un aporte distinto";

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalContributionServiceImpl.class);

    /**
     * Repository used to lock the goal and read it on a replay.
     */
    private final GoalRepository goalRepository;

    /**
     * Repository of the students' contribution rows.
     */
    private final GoalContributionRepository contributionRepository;

    /**
     * Repository of the idempotency records.
     */
    private final GoalContributionRequestRepository requestRepository;

    /**
     * Service computing the contribution's content fingerprint.
     */
    private final RequestFingerprintService requestFingerprintService;

    /**
     * Guard that rejects a course whose cohort is not ACTIVE (US-7362).
     */
    private final CourseMarketAvailabilityService courseMarketAvailabilityService;

    /**
     * Guard that requires the requester to be a student of the course.
     */
    private final CourseMembershipService courseMembershipService;

    /**
     * Pure calculator of the effective amount (US-9473 T02).
     */
    private final GoalContributionCalculator calculator;

    /**
     * Outbox port for the hold and increase commands (US-9472).
     */
    private final BankHoldClient bankHoldClient;

    /**
     * Goal configuration, for the hold TTL margin.
     */
    private final GoalProperties goalProperties;

    /**
     * Programmatic transaction boundary, self-invocation-safe.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Clock used to evaluate {@code closes_at} and the hold TTL.
     */
    private final Clock clock;

    /**
     * Push signal of the staff contributors table (tpi-market#445).
     */
    private final GoalContributorsResourceSignal contributorsSignal;

    /**
     * {@inheritDoc}
     */
    @Override
    public GoalContributionResponseDto contribute(UUID organizationId, String courseId, Long goalId,
            String studentId, GoalContributionRequestDto request) {
        String student = requireIds(courseId, studentId);
        String key = request.idempotencyKey();
        String fingerprint = requestFingerprintService.fingerprintContribution(student, courseId, goalId,
                request.amount());
        Optional<GoalContributionResponseDto> replayed = findReplay(organizationId, student, key, fingerprint);
        if (replayed.isPresent()) {
            return replayed.get();
        }
        courseMarketAvailabilityService.requireEnabled(courseId, student);
        courseMembershipService.requireStudent(courseId, student);
        try {
            return transactionTemplate.execute(
                    status -> contributeLocked(organizationId, courseId, goalId, student, request, fingerprint));
        } catch (DataIntegrityViolationException ex) {
            if (!isIdempotencyKeyViolation(ex)) {
                throw ex;
            }
            return findReplay(organizationId, student, key, fingerprint).orElseThrow(() -> ex);
        }
    }

    /**
     * Trims the student id and rejects ids Accounting cannot carry: a blank
     * student id (403) or an id longer than 36 characters (400), as the
     * purchase does.
     *
     * @param courseId identifier of the course cohort
     * @param studentId raw requester id from the gateway
     * @return the trimmed student id
     */
    private static String requireIds(String courseId, String studentId) {
        String student = studentId == null ? null : studentId.trim();
        if (student == null || student.isEmpty()) {
            throw new StudentNotEnrolledException(student, courseId);
        }
        if (!ExternalId.fits(courseId) || !ExternalId.fits(student)) {
            throw new InvalidRequestException(ExternalId.fits(courseId) ? "studentId" : "courseId", String.format(
                    "El identificador del curso y el del alumno deben tener como máximo %d caracteres.",
                    ExternalId.MAX_LENGTH), MarketErrorCode.VALIDATION_TOO_LONG,
                    MarketException.params("max", ExternalId.MAX_LENGTH));
        }
        return student;
    }

    /**
     * Runs the contribution under the goal's row lock, inside the
     * transaction.
     *
     * @param organizationId organization of the caller
     * @param courseId identifier of the course cohort
     * @param goalId identifier of the collective goal
     * @param student trimmed student id
     * @param request validated amount and idempotency key
     * @param fingerprint the request's content fingerprint
     * @return the accepted contribution, or a replay found after the lock
     */
    private GoalContributionResponseDto contributeLocked(UUID organizationId, String courseId, Long goalId,
            String student, GoalContributionRequestDto request, String fingerprint) {
        GoalEntity goal = goalRepository
                .findByIdAndCourseIdAndDeletedFalseForUpdate(organizationId, goalId, courseId)
                .orElseThrow(() -> new GoalNotFoundException(String.format(
                        "La meta colectiva con id '%s' no existe en el curso '%s'.", goalId, courseId)));
        Optional<GoalContributionResponseDto> replayed = findReplay(organizationId, student,
                request.idempotencyKey(), fingerprint);
        if (replayed.isPresent()) {
            return replayed.get();
        }
        requireOpen(goal);
        GoalContributionEntity existing = contributionRepository
                .findByOrganizationIdAndGoalIdAndStudentId(organizationId, goalId, student).orElse(null);
        requireAcceptsContribution(goal, existing);
        GoalContributionCalculation calculation = calculator.calculate(goal, existing, request.amount());
        GoalContributionEntity contribution = calculation.firstContribution()
                ? requestHold(goal, existing, student, calculation)
                : requestIncrease(goal, existing, student, calculation);
        goal.commit(calculation.effective());
        GoalContributionRequestEntity saved = requestRepository.save(GoalContributionRequestEntity.builder()
                .organizationId(goal.getOrganizationId())
                .goalId(goalId)
                .studentId(student)
                .idempotencyKey(request.idempotencyKey())
                .requestFingerprint(fingerprint)
                .contributionId(contribution.getId())
                .requestedAmount(calculation.requested())
                .effectiveAmount(calculation.effective())
                .build());
        LOGGER.info("Contribution accepted: goalId={}, contributionId={}, first={}, effective={}",
                goalId, contribution.getId(), calculation.firstContribution(), calculation.effective());
        return toResponse(saved, contribution, goal);
    }

    /**
     * Rejects a goal that is not {@code OPEN} or whose {@code closes_at} is
     * not after now.
     *
     * @param goal the locked goal
     */
    private void requireOpen(GoalEntity goal) {
        if (goal.getStatus() != GoalStatus.OPEN || !goal.getClosesAt().isAfter(LocalDateTime.now(clock))) {
            throw new GoalNotOpenException(String.format("La meta '%d' no está abierta a aportes.", goal.getId()));
        }
    }

    /**
     * Rejects a student whose contribution is in flight (D15), charged or
     * released.
     *
     * @param goal the locked goal
     * @param existing the student's contribution, or {@code null}
     */
    private static void requireAcceptsContribution(GoalEntity goal, GoalContributionEntity existing) {
        if (existing == null) {
            return;
        }
        GoalContributionStatus status = existing.getStatus();
        if (status.isInFlight()) {
            throw new ContributionInProgressException(goal.getId());
        }
        if (status == GoalContributionStatus.CHARGED || status == GoalContributionStatus.RELEASED) {
            throw new GoalNotOpenException(String.format("La meta '%d' ya no acepta aportes tuyos.", goal.getId()));
        }
    }

    /**
     * Moves a new or {@code REJECTED} contribution to {@code HOLD_REQUESTED},
     * saves it to get its id, and writes {@code HOLD_CREATE_REQUESTED}.
     *
     * @param goal the locked goal
     * @param existing the student's {@code REJECTED} row, or {@code null}
     * @param student trimmed student id
     * @param calculation the computed amounts
     * @return the saved contribution
     */
    private GoalContributionEntity requestHold(GoalEntity goal, GoalContributionEntity existing, String student,
            GoalContributionCalculation calculation) {
        long ttlSeconds = ttlSeconds(goal);
        GoalContributionEntity row = existing != null ? existing : GoalContributionEntity.builder()
                .organizationId(goal.getOrganizationId())
                .goalId(goal.getId())
                .studentId(student)
                .itemStatus(GoalContributionEntity.initialItemStatusFor(goal.getBenefitType()))
                .build();
        row.requestHold(calculation.effective());
        GoalContributionEntity saved = contributionRepository.save(row);
        bankHoldClient.requestHold(SagaRouting.goalContribution(saved.getId(), student, goal.getCourseId(),
                goal.bankOrderId(), goal.getOrganizationId()),
                new BankHoldRequestDto(goal.bankOrderId(), student, goal.getCourseId(), ORDER_TYPE,
                        calculation.effective(), ttlSeconds));
        return saved;
    }

    /**
     * Moves a {@code HELD} contribution to {@code INCREASE_REQUESTED} and
     * writes {@code HOLD_INCREASE_REQUESTED} with the hold's new total.
     *
     * @param goal the locked goal
     * @param existing the student's {@code HELD} row
     * @param student trimmed student id
     * @param calculation the computed amounts
     * @return the updated contribution
     */
    private GoalContributionEntity requestIncrease(GoalEntity goal, GoalContributionEntity existing,
            String student, GoalContributionCalculation calculation) {
        GoalContributionStatus previous = existing.getStatus();
        existing.requestIncrease(calculation.effective());
        contributorsSignal.moved(goal, previous, existing.getStatus());
        BigDecimal newTotal = existing.getConfirmedAmount().add(calculation.effective());
        bankHoldClient.increaseHold(SagaRouting.goalContribution(existing.getId(), student, goal.getCourseId(),
                goal.bankOrderId(), goal.getOrganizationId()),
                new BankHoldIncreaseRequestDto(existing.getHoldId(), newTotal));
        return existing;
    }

    /**
     * Seconds from now to effective closing deadline (uses
     * {@code pendingClosesAt} when an extension is pending, otherwise
     * {@code closes_at}), rounded up, plus the margin, so the hold never
     * expires before the closing settlement or refund (US-9477, D20).
     *
     * @param goal the collective goal
     * @return the hold's {@code ttl_seconds}, at least 1
     */
    private long ttlSeconds(GoalEntity goal) {
        LocalDateTime closesAt = goal.getPendingClosesAt() != null
                ? goal.getPendingClosesAt()
                : goal.getClosesAt();
        return ttlSeconds(goal.getId(), closesAt);
    }

    /**
     * Seconds from now to {@code closes_at}, rounded up, plus the margin, so
     * the hold never expires before the closing settlement or refund. When
     * the required lifetime exceeds {@code market.goals.hold-max-ttl},
     * the contribution is rejected fail-fast without requesting a hold.
     *
     * @param goalId the goal identifier, for logging if rejected
     * @param closesAt the goal's closing time, after now
     * @return the hold's {@code ttl_seconds}
     * @throws GoalHoldRejectedException when the required lifetime exceeds maximum
     */
    long ttlSeconds(Long goalId, LocalDateTime closesAt) {
        long computed = HoldTtl.seconds(LocalDateTime.now(clock), closesAt, goalProperties.getHoldTtlMargin());
        if (HoldTtl.exceeds(computed, goalProperties.getHoldMaxTtl())) {
            LOGGER.warn("Goal hold TTL exceeds maximum: goalId={}, computedSeconds={}, maxSeconds={}",
                    goalId, computed, goalProperties.getHoldMaxTtl().toSeconds());
            throw new GoalHoldRejectedException(HttpStatus.CONFLICT, MarketErrorCode.MARKET_HOLD_REJECTED,
                    Map.of("holdReason", "INVALID_TTL"), OrderRejectionMessageServiceImpl.INVALID_TTL_MESSAGE);
        }
        return computed;
    }

    /**
     * Looks up the record of a student's idempotency key and replays it, or
     * rejects a different content as a conflict.
     *
     * @param organizationId organization the key is scoped to
     * @param student trimmed student id
     * @param key client idempotency key
     * @param fingerprint the current request's fingerprint
     * @return the replayed response, or empty when the key is new
     */
    private Optional<GoalContributionResponseDto> findReplay(UUID organizationId, String student, String key,
            String fingerprint) {
        return requestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(organizationId, student, key)
                .map(record -> replayOrConflict(record, key, fingerprint));
    }

    /**
     * Replays a record with the same fingerprint: amounts from the record,
     * status and progress from the current rows.
     *
     * @param record the stored idempotency record
     * @param key client idempotency key
     * @param fingerprint the current request's fingerprint
     * @return the replayed response
     */
    private GoalContributionResponseDto replayOrConflict(GoalContributionRequestEntity record, String key,
            String fingerprint) {
        if (!fingerprint.equals(record.getRequestFingerprint())) {
            LOGGER.warn("Contribution idempotency key reused with another content: goalId={}", record.getGoalId());
            throw new IdempotencyKeyConflictException(key, CONFLICTING_OPERATION);
        }
        GoalContributionEntity contribution = contributionRepository.findById(record.getContributionId())
                .orElseThrow(() -> new IllegalStateException(
                        "Contribution " + record.getContributionId() + " of an idempotency record is missing"));
        GoalEntity goal = goalRepository.findById(record.getGoalId())
                .orElseThrow(() -> new IllegalStateException(
                        "Goal " + record.getGoalId() + " of an idempotency record is missing"));
        LOGGER.info("Contribution replayed: goalId={}, contributionId={}", goal.getId(), contribution.getId());
        return toResponse(record, contribution, goal);
    }

    /**
     * Builds the accepted response from the record, the contribution and the
     * goal (D16: the goal's confirmed amount, not the committed one).
     *
     * @param record the idempotency record
     * @param contribution the student's contribution
     * @param goal the goal
     * @return the response
     */
    private static GoalContributionResponseDto toResponse(GoalContributionRequestEntity record,
            GoalContributionEntity contribution, GoalEntity goal) {
        return GoalContributionResponseDto.builder()
                .contributionId(contribution.getId())
                .requestedAmount(record.getRequestedAmount())
                .effectiveAmount(record.getEffectiveAmount())
                .status(contribution.getStatus())
                .myTotalAmount(contribution.getConfirmedAmount().add(contribution.getPendingAmount()))
                .goalConfirmedAmount(goal.getConfirmedAmount())
                .goalTargetAmount(goal.getTargetAmount())
                .build();
    }

    /**
     * Narrows an integrity violation to the idempotency unique constraint,
     * by a case-insensitive substring match like the purchase's.
     *
     * @param ex the caught exception
     * @return whether {@code ex} was caused by that constraint
     */
    private static boolean isIdempotencyKeyViolation(DataIntegrityViolationException ex) {
        if (!(ex.getCause() instanceof ConstraintViolationException cve)) {
            return false;
        }
        String constraintName = cve.getConstraintName();
        return constraintName != null && constraintName.toUpperCase(Locale.ROOT)
                .contains(GoalContributionRequestEntity.IDEMPOTENCY_KEY_CONSTRAINT.toUpperCase(Locale.ROOT));
    }
}
