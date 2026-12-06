package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionResponseDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionRequestEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionAboveStudentMaxException;
import ar.edu.utn.frc.tup.p4.exceptions.ContributionInProgressException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalHoldRejectedException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotOpenException;
import ar.edu.utn.frc.tup.p4.exceptions.IdempotencyKeyConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRequestRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.RequestFingerprintService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("GoalContributionServiceImpl: a student's contribution to a collective goal (US-9473 T03)")
class GoalContributionServiceImplTest {

    private static final String COURSE_ID = "COURSE_GOAL_T03";
    private static final String STUDENT_ID = "usr-student-t03";
    private static final Long GOAL_ID = 11L;
    private static final Long CONTRIBUTION_ID = 55L;
    private static final String KEY = "9f8a84a3-7bf1-4e8c-9c3f-9189bfa8102d";
    private static final UUID GOAL_REF = UUID.fromString("0b6f5c1e-2d1a-4f7e-9a51-3c1d2e4f5a6b");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 20, 10, 0);
    private static final String UNIQUE_KEY_CONSTRAINT =
            "PUBLIC.UK_GOAL_CONTRIBUTION_REQUEST_STUDENT_IDEMPOTENCY_KEY INDEX PUBLIC.X";

    @Mock
    private GoalRepository goalRepository;

    @Mock
    private GoalContributionRepository contributionRepository;

    @Mock
    private GoalContributionRequestRepository requestRepository;

    @Mock
    private CourseMarketAvailabilityService courseMarketAvailabilityService;

    @Mock
    private CourseMembershipService courseMembershipService;

    @Mock
    private BankHoldClient bankHoldClient;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher resourceChangedPublisher;

    private final RequestFingerprintService fingerprintService = new RequestFingerprintServiceImpl();

    private GoalContributionServiceImpl service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        service = new GoalContributionServiceImpl(goalRepository, contributionRepository, requestRepository,
                fingerprintService, courseMarketAvailabilityService, courseMembershipService,
                new GoalContributionCalculator(), bankHoldClient, new GoalProperties(),
                new TransactionTemplate(transactionManager), clock,
                new GoalContributorsResourceSignal(resourceChangedPublisher));
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static BigDecimal coins(long amount) {
        return BigDecimal.valueOf(amount).setScale(2);
    }

    private static GoalEntity freeGoal(long committed, long confirmed, Long maxPerStudent) {
        return goal(GoalContributionMode.FREE, committed, confirmed, maxPerStudent, null);
    }

    private static GoalEntity goal(GoalContributionMode mode, long committed, long confirmed, Long maxPerStudent,
            Long fixedAmount) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .goalRef(GOAL_REF)
                .courseId(COURSE_ID)
                .professorId("PROF_T03")
                .title("Meta colectiva del aporte")
                .benefitType(GoalBenefitType.ITEM)
                .targetAmount(coins(1200))
                .committedAmount(coins(committed))
                .confirmedAmount(coins(confirmed))
                .contributorsCount(confirmed > 0 ? 2 : 0)
                .contributionMode(mode)
                .maxPerStudent(maxPerStudent == null ? null : coins(maxPerStudent))
                .fixedAmount(fixedAmount == null ? null : coins(fixedAmount))
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(NOW.plusDays(2).plusSeconds(30).plusNanos(500_000_000))
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build();
    }

    private static GoalContributionEntity contribution(GoalContributionStatus status, long confirmed, long pending) {
        return GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(CONTRIBUTION_ID)
                .goalId(GOAL_ID)
                .studentId(STUDENT_ID)
                .holdId(confirmed > 0 ? "h1" : null)
                .status(status)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .confirmedAmount(coins(confirmed))
                .pendingAmount(coins(pending))
                .build();
    }

    private static GoalContributionRequestDto request(long amount) {
        return new GoalContributionRequestDto(BigDecimal.valueOf(amount), KEY);
    }

    private String fingerprintOf(long amount) {
        return fingerprintService.fingerprintContribution(STUDENT_ID, COURSE_ID, GOAL_ID, BigDecimal.valueOf(amount));
    }

    private static GoalContributionRequestEntity record(String fingerprint, long requested, long effective) {
        return GoalContributionRequestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(GOAL_ID)
                .studentId(STUDENT_ID)
                .idempotencyKey(KEY)
                .requestFingerprint(fingerprint)
                .contributionId(CONTRIBUTION_ID)
                .requestedAmount(coins(requested))
                .effectiveAmount(coins(effective))
                .build();
    }

    private void lockReturns(GoalEntity goal) {
        when(goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                .thenReturn(Optional.of(goal));
    }

    private void noRecord() {
        when(requestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, STUDENT_ID, KEY)).thenReturn(Optional.empty());
    }

    private void existingContribution(GoalContributionEntity existing) {
        when(contributionRepository.findByOrganizationIdAndGoalIdAndStudentId(TestOrganizations.ORG_A, GOAL_ID, STUDENT_ID))
                .thenReturn(Optional.ofNullable(existing));
    }

    private void savesAssignIds() {
        when(contributionRepository.save(any(GoalContributionEntity.class))).thenAnswer(invocation -> {
            GoalContributionEntity row = invocation.getArgument(0);
            if (row.getId() == null) {
                row.setId(CONTRIBUTION_ID);
            }
            return row;
        });
    }

    private void recordSaveReturnsArgument() {
        when(requestRepository.save(any(GoalContributionRequestEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static DataIntegrityViolationException violation(String constraintName) {
        ConstraintViolationException cve = new ConstraintViolationException(
                "duplicate key", new SQLException("duplicate"), constraintName);
        return new DataIntegrityViolationException("could not execute statement", cve);
    }

    private GoalContributionResponseDto contribute(long amount) {
        return service.contribute(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID, request(amount));
    }

    // ---- tests ---------------------------------------------------------------------------------

    @Nested
    @DisplayName("Requester ids")
    class RequesterIds {

        @Test
        @DisplayName("a blank student id is not enrolled and nothing is called")
        void blankStudentIsRejected() {
            assertThatThrownBy(() -> service.contribute(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, "  ", request(200)))
                    .isInstanceOf(StudentNotEnrolledException.class);

            verifyNoInteractions(requestRepository, courseMarketAvailabilityService, courseMembershipService,
                    goalRepository, bankHoldClient);
        }

        @Test
        @DisplayName("a missing student id is not enrolled and nothing is called")
        void missingStudentIsRejected() {
            assertThatThrownBy(() -> service.contribute(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, null, request(200)))
                    .isInstanceOf(StudentNotEnrolledException.class);

            verifyNoInteractions(requestRepository, courseMarketAvailabilityService, goalRepository);
        }

        @Test
        @DisplayName("a student id longer than 36 characters is a 400 before calling Cursos")
        void studentIdTooLongIsRejected() {
            String longId = "s".repeat(37);

            assertThatThrownBy(() -> service.contribute(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, longId, request(200)))
                    .isInstanceOfSatisfying(InvalidRequestException.class, ex -> {
                        assertThat(ex.getField()).isEqualTo("studentId");
                        assertThat(ex.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_TOO_LONG);
                    });

            verifyNoInteractions(courseMarketAvailabilityService, courseMembershipService, goalRepository);
        }

        @Test
        @DisplayName("a course id longer than 36 characters is a 400 before calling Cursos")
        void courseIdTooLongIsRejected() {
            assertThatThrownBy(() -> service.contribute(TestOrganizations.ORG_A, "c".repeat(37), GOAL_ID, STUDENT_ID, request(200)))
                    .isInstanceOfSatisfying(InvalidRequestException.class,
                            ex -> assertThat(ex.getField()).isEqualTo("courseId"));

            verifyNoInteractions(courseMarketAvailabilityService, courseMembershipService, goalRepository);
        }

        @Test
        @DisplayName("the student id is trimmed before it is used")
        void studentIdIsTrimmed() {
            noRecord();
            lockReturns(freeGoal(0, 0, null));
            existingContribution(null);
            savesAssignIds();
            recordSaveReturnsArgument();

            service.contribute(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, "  " + STUDENT_ID + "  ", request(200));

            verify(courseMembershipService).requireStudent(COURSE_ID, STUDENT_ID);
        }
    }

    @Nested
    @DisplayName("Contribution idempotency")
    class Idempotency {

        @Test
        @DisplayName("a retry with the same body is replayed before Cursos, without a hold or a commit")
        void retryIsReplayedBeforeCursos() {
            GoalEntity goal = freeGoal(200, 200, null);
            when(requestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, STUDENT_ID, KEY))
                    .thenReturn(Optional.of(record(fingerprintOf(200), 200, 200)));
            when(contributionRepository.findById(CONTRIBUTION_ID))
                    .thenReturn(Optional.of(contribution(GoalContributionStatus.HELD, 200, 0)));
            when(goalRepository.findById(GOAL_ID)).thenReturn(Optional.of(goal));

            GoalContributionResponseDto response = contribute(200);

            assertThat(response.contributionId()).isEqualTo(CONTRIBUTION_ID);
            assertThat(response.requestedAmount()).isEqualByComparingTo("200");
            assertThat(response.effectiveAmount()).isEqualByComparingTo("200");
            assertThat(response.status()).isEqualTo(GoalContributionStatus.HELD);
            assertThat(response.myTotalAmount()).isEqualByComparingTo("200");
            assertThat(response.goalConfirmedAmount()).isEqualByComparingTo("200");
            assertThat(response.goalTargetAmount()).isEqualByComparingTo("1200");
            verifyNoInteractions(courseMarketAvailabilityService, courseMembershipService, bankHoldClient,
                    transactionManager);
            assertThat(goal.getCommittedAmount()).isEqualByComparingTo("200");
        }

        @Test
        @DisplayName("a retry with 200.00 replays a contribution of 200")
        void equivalentAmountIsReplayed() {
            when(requestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, STUDENT_ID, KEY))
                    .thenReturn(Optional.of(record(fingerprintOf(200), 200, 200)));
            when(contributionRepository.findById(CONTRIBUTION_ID))
                    .thenReturn(Optional.of(contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 200)));
            when(goalRepository.findById(GOAL_ID)).thenReturn(Optional.of(freeGoal(200, 0, null)));

            GoalContributionResponseDto response = service.contribute(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID,
                    new GoalContributionRequestDto(new BigDecimal("200.00"), KEY));

            assertThat(response.contributionId()).isEqualTo(CONTRIBUTION_ID);
            assertThat(response.myTotalAmount()).isEqualByComparingTo("200");
        }

        @Test
        @DisplayName("the same key with another amount is a conflict naming a contribution")
        void sameKeyOtherAmountIsConflict() {
            when(requestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, STUDENT_ID, KEY))
                    .thenReturn(Optional.of(record(fingerprintOf(200), 200, 200)));

            assertThatThrownBy(() -> contribute(300))
                    .isInstanceOf(IdempotencyKeyConflictException.class)
                    .hasMessageContaining("un aporte distinto");

            verifyNoInteractions(courseMarketAvailabilityService, courseMembershipService, bankHoldClient);
        }

        @Test
        @DisplayName("a replayed record whose contribution is gone is an internal error")
        void replayWithoutContributionFails() {
            when(requestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, STUDENT_ID, KEY))
                    .thenReturn(Optional.of(record(fingerprintOf(200), 200, 200)));
            when(contributionRepository.findById(CONTRIBUTION_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> contribute(200)).isInstanceOf(IllegalStateException.class);
        }

        @Test
        @DisplayName("a replayed record whose goal is gone is an internal error")
        void replayWithoutGoalFails() {
            when(requestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, STUDENT_ID, KEY))
                    .thenReturn(Optional.of(record(fingerprintOf(200), 200, 200)));
            when(contributionRepository.findById(CONTRIBUTION_ID))
                    .thenReturn(Optional.of(contribution(GoalContributionStatus.HELD, 200, 0)));
            when(goalRepository.findById(GOAL_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> contribute(200)).isInstanceOf(IllegalStateException.class);
        }

        @Test
        @DisplayName("a concurrent retry that finds the record after the lock is replayed without a hold")
        void retryFoundUnderLockIsReplayed() {
            GoalEntity goal = freeGoal(200, 0, null);
            when(requestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, STUDENT_ID, KEY))
                    .thenReturn(Optional.empty(), Optional.of(record(fingerprintOf(200), 200, 200)));
            lockReturns(goal);
            when(contributionRepository.findById(CONTRIBUTION_ID))
                    .thenReturn(Optional.of(contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 200)));
            when(goalRepository.findById(GOAL_ID)).thenReturn(Optional.of(goal));

            GoalContributionResponseDto response = contribute(200);

            assertThat(response.contributionId()).isEqualTo(CONTRIBUTION_ID);
            assertThat(response.status()).isEqualTo(GoalContributionStatus.HOLD_REQUESTED);
            verifyNoInteractions(bankHoldClient);
            verify(contributionRepository, never()).save(any());
            verify(requestRepository, never()).save(any());
            assertThat(goal.getCommittedAmount()).isEqualByComparingTo("200");
        }

        @Test
        @DisplayName("losing the unique-constraint race replays the winning record after the rollback")
        void uniqueRaceIsReplayed() {
            GoalEntity goal = freeGoal(0, 0, null);
            when(requestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, STUDENT_ID, KEY))
                    .thenReturn(Optional.empty(), Optional.empty(),
                            Optional.of(record(fingerprintOf(200), 200, 200)));
            lockReturns(goal);
            existingContribution(null);
            savesAssignIds();
            when(requestRepository.save(any(GoalContributionRequestEntity.class)))
                    .thenThrow(violation(UNIQUE_KEY_CONSTRAINT));
            when(contributionRepository.findById(CONTRIBUTION_ID))
                    .thenReturn(Optional.of(contribution(GoalContributionStatus.HOLD_REQUESTED, 0, 200)));
            when(goalRepository.findById(GOAL_ID)).thenReturn(Optional.of(freeGoal(200, 0, null)));

            GoalContributionResponseDto response = contribute(200);

            assertThat(response.contributionId()).isEqualTo(CONTRIBUTION_ID);
            verify(transactionManager).rollback(any());
        }

        @Test
        @DisplayName("losing the unique-constraint race against another body is a conflict")
        void uniqueRaceWithOtherBodyIsConflict() {
            when(requestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, STUDENT_ID, KEY))
                    .thenReturn(Optional.empty(), Optional.empty(),
                            Optional.of(record("another-fingerprint", 300, 300)));
            lockReturns(freeGoal(0, 0, null));
            existingContribution(null);
            savesAssignIds();
            when(requestRepository.save(any(GoalContributionRequestEntity.class)))
                    .thenThrow(violation(UNIQUE_KEY_CONSTRAINT));

            assertThatThrownBy(() -> contribute(200)).isInstanceOf(IdempotencyKeyConflictException.class);
        }

        @Test
        @DisplayName("a unique-constraint race whose winner cannot be read again rethrows the violation")
        void uniqueRaceWithoutWinnerRethrows() {
            noRecord();
            lockReturns(freeGoal(0, 0, null));
            existingContribution(null);
            savesAssignIds();
            DataIntegrityViolationException violation = violation(UNIQUE_KEY_CONSTRAINT);
            when(requestRepository.save(any(GoalContributionRequestEntity.class))).thenThrow(violation);

            assertThatThrownBy(() -> contribute(200)).isSameAs(violation);
        }

        @Test
        @DisplayName("any other integrity violation propagates")
        void otherViolationPropagates() {
            noRecord();
            lockReturns(freeGoal(0, 0, null));
            existingContribution(null);
            savesAssignIds();
            DataIntegrityViolationException violation = violation("fk_some_other_constraint");
            when(requestRepository.save(any(GoalContributionRequestEntity.class))).thenThrow(violation);

            assertThatThrownBy(() -> contribute(200)).isSameAs(violation);
        }

        @Test
        @DisplayName("a constraint violation without a constraint name propagates")
        void violationWithoutConstraintNamePropagates() {
            noRecord();
            lockReturns(freeGoal(0, 0, null));
            existingContribution(null);
            savesAssignIds();
            DataIntegrityViolationException violation = violation(null);
            when(requestRepository.save(any(GoalContributionRequestEntity.class))).thenThrow(violation);

            assertThatThrownBy(() -> contribute(200)).isSameAs(violation);
        }

        @Test
        @DisplayName("an integrity violation without a constraint cause propagates")
        void violationWithoutConstraintPropagates() {
            noRecord();
            lockReturns(freeGoal(0, 0, null));
            existingContribution(null);
            savesAssignIds();
            DataIntegrityViolationException violation = new DataIntegrityViolationException("no cause");
            when(requestRepository.save(any(GoalContributionRequestEntity.class))).thenThrow(violation);

            assertThatThrownBy(() -> contribute(200)).isSameAs(violation);
        }
    }

    @Nested
    @DisplayName("Access guards")
    class AccessGuards {

        @Test
        @DisplayName("the market is checked, then the enrolment, then the goal is locked")
        void guardsRunInOrderBeforeTheLock() {
            noRecord();
            lockReturns(freeGoal(0, 0, null));
            existingContribution(null);
            savesAssignIds();
            recordSaveReturnsArgument();

            contribute(200);

            InOrder order = inOrder(courseMarketAvailabilityService, courseMembershipService, goalRepository);
            order.verify(courseMarketAvailabilityService).requireEnabled(COURSE_ID, STUDENT_ID);
            order.verify(courseMembershipService).requireStudent(COURSE_ID, STUDENT_ID);
            order.verify(goalRepository).findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID);
        }

        @Test
        @DisplayName("a disabled market is rejected without checking the enrolment or locking the goal")
        void disabledMarketIsRejected() {
            noRecord();
            when(courseMarketAvailabilityService.requireEnabled(COURSE_ID, STUDENT_ID))
                    .thenThrow(new CourseMarketDisabledException(COURSE_ID));

            assertThatThrownBy(() -> contribute(200)).isInstanceOf(CourseMarketDisabledException.class);

            verifyNoInteractions(courseMembershipService, goalRepository, transactionManager);
        }

        @Test
        @DisplayName("a user who is not a student of the course is rejected without locking the goal")
        void notEnrolledIsRejected() {
            noRecord();
            doThrow(new StudentNotEnrolledException(STUDENT_ID, COURSE_ID))
                    .when(courseMembershipService).requireStudent(COURSE_ID, STUDENT_ID);

            assertThatThrownBy(() -> contribute(200)).isInstanceOf(StudentNotEnrolledException.class);

            verifyNoInteractions(goalRepository, transactionManager);
        }
    }

    @Nested
    @DisplayName("Goal lock and open state")
    class GoalState {

        @Test
        @DisplayName("a goal missing from the course is not found")
        void missingGoalIsNotFound() {
            noRecord();
            when(goalRepository.findByIdAndCourseIdAndDeletedFalseForUpdate(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> contribute(200)).isInstanceOf(GoalNotFoundException.class);
        }

        @Test
        @DisplayName("a goal that is not OPEN is rejected")
        void goalNotOpenIsRejected() {
            noRecord();
            GoalEntity goal = freeGoal(1200, 1200, null);
            goal.startSettling();
            lockReturns(goal);

            assertThatThrownBy(() -> contribute(200)).isInstanceOf(GoalNotOpenException.class);
            verifyNoInteractions(bankHoldClient);
        }

        @Test
        @DisplayName("an OPEN goal whose closes_at is now is rejected")
        void goalClosingNowIsRejected() {
            noRecord();
            GoalEntity goal = freeGoal(0, 0, null);
            goal.setClosesAt(NOW);
            lockReturns(goal);

            assertThatThrownBy(() -> contribute(200)).isInstanceOf(GoalNotOpenException.class);
        }
    }

    @Nested
    @DisplayName("One contribution in flight (D15)")
    class InFlight {

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = GoalContributionStatus.class, names = {"HOLD_REQUESTED", "INCREASE_REQUESTED"})
        @DisplayName("a contribution waiting for Accounting blocks a new one")
        void inFlightIsRejected(GoalContributionStatus status) {
            noRecord();
            lockReturns(freeGoal(300, 100, null));
            existingContribution(contribution(status, status == GoalContributionStatus.HOLD_REQUESTED ? 0 : 100, 200));

            assertThatThrownBy(() -> contribute(100)).isInstanceOf(ContributionInProgressException.class);
            verifyNoInteractions(bankHoldClient);
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = GoalContributionStatus.class, names = {"CHARGED", "RELEASED"})
        @DisplayName("a closed contribution on an OPEN goal no longer accepts contributions")
        void closedContributionIsRejected(GoalContributionStatus status) {
            noRecord();
            lockReturns(freeGoal(300, 300, null));
            existingContribution(contribution(status, 100, 0));

            assertThatThrownBy(() -> contribute(100))
                    .isInstanceOf(GoalNotOpenException.class)
                    .hasMessageContaining("ya no acepta aportes tuyos");
            verifyNoInteractions(bankHoldClient);
        }
    }

    @Nested
    @DisplayName("First contribution requests a hold")
    class FirstContribution {

        @Test
        @DisplayName("a new row is saved before HOLD_CREATE_REQUESTED, which carries goal_ref, COLLECTIVE_PURCHASE and the TTL")
        void newRowRequestsHold() {
            noRecord();
            lockReturns(freeGoal(0, 0, null));
            existingContribution(null);
            savesAssignIds();
            recordSaveReturnsArgument();

            GoalContributionResponseDto response = contribute(200);

            ArgumentCaptor<GoalContributionEntity> row = ArgumentCaptor.forClass(GoalContributionEntity.class);
            ArgumentCaptor<SagaRouting> routing = ArgumentCaptor.forClass(SagaRouting.class);
            ArgumentCaptor<BankHoldRequestDto> command = ArgumentCaptor.forClass(BankHoldRequestDto.class);
            InOrder order = inOrder(contributionRepository, bankHoldClient);
            order.verify(contributionRepository).save(row.capture());
            order.verify(bankHoldClient).requestHold(routing.capture(), command.capture());

            assertThat(row.getValue().getStatus()).isEqualTo(GoalContributionStatus.HOLD_REQUESTED);
            assertThat(row.getValue().getPendingAmount()).isEqualByComparingTo("200");
            assertThat(row.getValue().getItemStatus()).isEqualTo(GoalItemDeliveryStatus.PENDING);
            assertThat(row.getValue().getGoalId()).isEqualTo(GOAL_ID);
            assertThat(row.getValue().getStudentId()).isEqualTo(STUDENT_ID);
            assertThat(routing.getValue()).isEqualTo(new SagaRouting(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION,
                    CONTRIBUTION_ID, STUDENT_ID, COURSE_ID + ":" + GOAL_REF, TestOrganizations.ORG_A));
            assertThat(command.getValue().orderId()).isEqualTo(GOAL_REF.toString());
            assertThat(command.getValue().studentId()).isEqualTo(STUDENT_ID);
            assertThat(command.getValue().courseId()).isEqualTo(COURSE_ID);
            assertThat(command.getValue().orderType()).isEqualTo("COLLECTIVE_PURCHASE");
            assertThat(command.getValue().amount()).isEqualByComparingTo("200");
            assertThat(command.getValue().ttlSeconds()).isEqualTo(172_831L + 3_600L);
            verify(bankHoldClient, never()).increaseHold(any(), any());
            assertThat(response.status()).isEqualTo(GoalContributionStatus.HOLD_REQUESTED);
            verify(resourceChangedPublisher, never()).publish(any(), any(), any(), any());
        }

        @Test
        @DisplayName("a closes_at on a whole second adds no extra second to the TTL")
        void wholeSecondTtl() {
            noRecord();
            GoalEntity goal = freeGoal(0, 0, null);
            goal.setClosesAt(NOW.plusDays(1));
            lockReturns(goal);
            existingContribution(null);
            savesAssignIds();
            recordSaveReturnsArgument();

            contribute(200);

            ArgumentCaptor<BankHoldRequestDto> command = ArgumentCaptor.forClass(BankHoldRequestDto.class);
            verify(bankHoldClient).requestHold(any(), command.capture());
            assertThat(command.getValue().ttlSeconds()).isEqualTo(86_400L + 3_600L);
        }

        @Test
        @DisplayName("when a goal has a pendingClosesAt extension, ttl_seconds uses pendingClosesAt (D20)")
        void pendingClosesAtUsedForTtl() {
            noRecord();
            GoalEntity goal = freeGoal(0, 0, null);
            goal.setClosesAt(NOW.plusDays(1));
            goal.setPendingClosesAt(NOW.plusDays(5));
            lockReturns(goal);
            existingContribution(null);
            savesAssignIds();
            recordSaveReturnsArgument();

            contribute(200);

            ArgumentCaptor<BankHoldRequestDto> command = ArgumentCaptor.forClass(BankHoldRequestDto.class);
            verify(bankHoldClient).requestHold(any(), command.capture());
            assertThat(command.getValue().ttlSeconds()).isEqualTo((5L * 86_400L) + 3_600L);
        }

        @Test
        @DisplayName("when closes_at exceeds holdMaxTtl, contribution is rejected with INVALID_TTL message without requesting a hold")
        void ttlSecondsExceedingHoldMaxTtlRejectsWithoutHold() {
            noRecord();
            GoalEntity goal = freeGoal(0, 0, null);
            // 70 days > 63 days default holdMaxTtl
            goal.setClosesAt(NOW.plusDays(70));
            lockReturns(goal);
            existingContribution(null);

            assertThatThrownBy(() -> contribute(200))
                    .isInstanceOf(GoalHoldRejectedException.class)
                    .satisfies(ex -> {
                        GoalHoldRejectedException rejection = (GoalHoldRejectedException) ex;
                        assertThat(rejection.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(rejection.getCode()).isEqualTo(MarketErrorCode.MARKET_HOLD_REJECTED);
                        assertThat(rejection.getParams()).containsEntry("holdReason", "INVALID_TTL");
                    })
                    .hasMessage(OrderRejectionMessageServiceImpl.INVALID_TTL_MESSAGE);

            verifyNoInteractions(bankHoldClient);
        }

        @Test
        @DisplayName("a goal with an external benefit starts the row as NOT_APPLICABLE")
        void externalBenefitRow() {
            noRecord();
            GoalEntity goal = freeGoal(0, 0, null);
            goal.setBenefitType(GoalBenefitType.EXTERNAL);
            lockReturns(goal);
            existingContribution(null);
            savesAssignIds();
            recordSaveReturnsArgument();

            contribute(200);

            ArgumentCaptor<GoalContributionEntity> row = ArgumentCaptor.forClass(GoalContributionEntity.class);
            verify(contributionRepository).save(row.capture());
            assertThat(row.getValue().getItemStatus()).isEqualTo(GoalItemDeliveryStatus.NOT_APPLICABLE);
        }

        @Test
        @DisplayName("a REJECTED row is retried on the same row with a new hold (R3)")
        void rejectedRowIsRetried() {
            noRecord();
            lockReturns(freeGoal(0, 0, null));
            GoalContributionEntity rejected = contribution(GoalContributionStatus.REJECTED, 0, 0);
            existingContribution(rejected);
            savesAssignIds();
            recordSaveReturnsArgument();

            contribute(150);

            assertThat(rejected.getStatus()).isEqualTo(GoalContributionStatus.HOLD_REQUESTED);
            assertThat(rejected.getPendingAmount()).isEqualByComparingTo("150");
            verify(contributionRepository).save(rejected);
            verify(bankHoldClient).requestHold(any(), any());
            verify(bankHoldClient, never()).increaseHold(any(), any());
        }

        @Test
        @DisplayName("FIXED ignores the request and holds the fee trimmed to what is missing")
        void fixedHoldsTrimmedFee() {
            noRecord();
            GoalEntity goal = goal(GoalContributionMode.FIXED, 1000, 1000, null, 500L);
            lockReturns(goal);
            existingContribution(null);
            savesAssignIds();
            recordSaveReturnsArgument();

            GoalContributionResponseDto response = contribute(500);

            assertThat(response.requestedAmount()).isEqualByComparingTo("500");
            assertThat(response.effectiveAmount()).isEqualByComparingTo("200");
            assertThat(goal.getCommittedAmount()).isEqualByComparingTo("1200");
        }
    }

    @Nested
    @DisplayName("Later contribution requests an increase")
    class LaterContribution {

        @Test
        @DisplayName("a HELD row moves to INCREASE_REQUESTED and asks the new total on the same hold")
        void heldRowRequestsIncrease() {
            noRecord();
            GoalEntity goal = freeGoal(500, 500, null);
            lockReturns(goal);
            GoalContributionEntity held = contribution(GoalContributionStatus.HELD, 300, 0);
            existingContribution(held);
            recordSaveReturnsArgument();

            GoalContributionResponseDto response = contribute(100);

            ArgumentCaptor<SagaRouting> routing = ArgumentCaptor.forClass(SagaRouting.class);
            ArgumentCaptor<BankHoldIncreaseRequestDto> command =
                    ArgumentCaptor.forClass(BankHoldIncreaseRequestDto.class);
            verify(bankHoldClient).increaseHold(routing.capture(), command.capture());
            verify(bankHoldClient, never()).requestHold(any(), any());
            assertThat(held.getStatus()).isEqualTo(GoalContributionStatus.INCREASE_REQUESTED);
            assertThat(held.getPendingAmount()).isEqualByComparingTo("100");
            assertThat(routing.getValue().aggregateId()).isEqualTo(CONTRIBUTION_ID);
            assertThat(routing.getValue().messageKey()).isEqualTo(COURSE_ID + ":" + GOAL_REF);
            assertThat(command.getValue().holdId()).isEqualTo("h1");
            assertThat(command.getValue().newTotalAmount()).isEqualByComparingTo("400");

            assertThat(response.effectiveAmount()).isEqualByComparingTo("100");
            assertThat(response.status()).isEqualTo(GoalContributionStatus.INCREASE_REQUESTED);
            assertThat(response.myTotalAmount()).isEqualByComparingTo("400");
            assertThat(response.goalConfirmedAmount()).isEqualByComparingTo("500");
            assertThat(response.goalTargetAmount()).isEqualByComparingTo("1200");
            verify(resourceChangedPublisher).publish(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID,
                    ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto.forCourseStaff(
                            "market.goal-contributors", COURSE_ID, "goal_id", GOAL_ID));
        }
    }

    @Nested
    @DisplayName("Commitment and record")
    class Commitment {

        @Test
        @DisplayName("the effective amount is committed, confirmed and contributors stay, and the record is saved")
        void commitsAndRecords() {
            noRecord();
            GoalEntity goal = freeGoal(1000, 800, null);
            lockReturns(goal);
            existingContribution(null);
            savesAssignIds();
            recordSaveReturnsArgument();

            GoalContributionResponseDto response = contribute(500);

            assertThat(goal.getCommittedAmount()).isEqualByComparingTo("1200");
            assertThat(goal.getConfirmedAmount()).isEqualByComparingTo("800");
            assertThat(goal.getContributorsCount()).isEqualTo(2);
            ArgumentCaptor<GoalContributionRequestEntity> saved =
                    ArgumentCaptor.forClass(GoalContributionRequestEntity.class);
            verify(requestRepository).save(saved.capture());
            assertThat(saved.getValue().getGoalId()).isEqualTo(GOAL_ID);
            assertThat(saved.getValue().getStudentId()).isEqualTo(STUDENT_ID);
            assertThat(saved.getValue().getIdempotencyKey()).isEqualTo(KEY);
            assertThat(saved.getValue().getRequestFingerprint()).isEqualTo(fingerprintOf(500));
            assertThat(saved.getValue().getContributionId()).isEqualTo(CONTRIBUTION_ID);
            assertThat(saved.getValue().getRequestedAmount()).isEqualByComparingTo("500");
            assertThat(saved.getValue().getEffectiveAmount()).isEqualByComparingTo("200");
            assertThat(response.contributionId()).isEqualTo(CONTRIBUTION_ID);
            assertThat(response.requestedAmount()).isEqualByComparingTo("500");
            assertThat(response.effectiveAmount()).isEqualByComparingTo("200");
            assertThat(response.myTotalAmount()).isEqualByComparingTo("200");
            assertThat(response.goalConfirmedAmount()).isEqualByComparingTo("800");
            verify(transactionManager).commit(any());
        }

        @Test
        @DisplayName("a calculator rejection writes nothing and rolls back")
        void calculatorRejectionLeavesNoTrace() {
            noRecord();
            GoalEntity goal = freeGoal(300, 300, 300L);
            lockReturns(goal);
            existingContribution(contribution(GoalContributionStatus.HELD, 300, 0));

            assertThatThrownBy(() -> contribute(50)).isInstanceOf(ContributionAboveStudentMaxException.class);

            verify(contributionRepository, never()).save(any());
            verify(requestRepository, never()).save(any());
            verifyNoInteractions(bankHoldClient);
            assertThat(goal.getCommittedAmount()).isEqualByComparingTo("300");
            verify(transactionManager).rollback(any());
            verify(goalRepository, never()).findById(anyLong());
        }
    }
}
