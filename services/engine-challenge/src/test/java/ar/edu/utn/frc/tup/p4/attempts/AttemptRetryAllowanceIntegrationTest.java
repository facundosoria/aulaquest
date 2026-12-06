package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptTarget;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptOpeningKind;
import ar.edu.utn.frc.tup.p4.attempts.model.OpeningOverrides;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAnnulment;
import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningTransactions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningTransactions.NextAttemptStake;
import ar.edu.utn.frc.tup.p4.attempts.service.RewardSnapshotCapture;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeFilters;
import ar.edu.utn.frc.tup.p4.progress.service.CourseGradeQueries;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptsExhaustedException;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.ActiveAttemptExistsException;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * PostgreSQL behavior of the cohort-aware retry allowance frozen by the first NORMAL attempt.
 *
 * <p>The series allowance is {@code min(version.retries, cohort PAR-13)} and must survive later
 * captures and academic versions. The partial unique index on budget-consuming or pending NORMAL series numbers
 * must reject a duplicate NORMAL number even when a fast close leaves no active attempt.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
    "spring.kafka.listener.auto-startup=false",
    "app.outbox.publisher-enabled=false",
    "app.correction.expiration-enabled=false",
    "app.practical-challenge.reconciliation.enabled=false",
    "app.theoretical-challenge.reconciliation.enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@MockitoBean(types = JwksRefreshJob.class)
class AttemptRetryAllowanceIntegrationTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID NODE = UUID.randomUUID();
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 10, 20, 10, 0);
    private static final int AWAIT_SECONDS = 10;

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(AttemptRetryAllowanceIntegrationTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("eureka.client.enabled", () -> "false");
    }

    @Autowired
    private AttemptOpeningTransactions transactions;
    @Autowired
    private AttemptRepository attempts;
    @Autowired
    private ChallengeRepository challenges;
    @Autowired
    private ChallengeVersionRepository versions;
    @Autowired
    private AttemptAnnulment annulment;
    @Autowired
    private CourseGradeQueries grades;
    @Autowired
    private OutboxEventRepository outbox;
    @Autowired
    private AttemptResultRepository results;
    @Autowired
    private JdbcTemplate jdbc;
    @MockitoBean
    private ContentConfirmation content;
    @MockitoBean
    private CourseAccessClient courseAccessClient;

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("TRUNCATE attempt_result, attempt, challenge_version, challenge CASCADE");
        when(content.isConfirmed(any())).thenReturn(true);
        when(courseAccessClient.isEditorOf(any(), any(), any())).thenReturn(true);
        when(courseAccessClient.belongsToOrganization(COURSE, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(true);
    }

    @Test
    @DisplayName("The first NORMAL attempt freezes the cohort-capped allowance for the whole series")
    void freezesTheCappedAllowanceAndReusesIt() {
        UUID challengeId = challenge(4).getChallengeId();

        AttemptEntity first = open(challengeId, 2);
        close(first);
        AttemptEntity second = open(challengeId, 3);
        close(second);
        AttemptEntity third = open(challengeId, 3);
        close(third);

        assertThat(first.getAttemptNumber()).isEqualTo(1);
        assertThat(first.getEffectiveRetries()).isEqualTo(2);
        assertThat(second.getAttemptNumber()).isEqualTo(2);
        assertThat(second.getEffectiveRetries()).isEqualTo(2);
        assertThat(third.getAttemptNumber()).isEqualTo(3);
        assertThat(third.getEffectiveRetries()).isEqualTo(2);
        assertThat(transactions.lifeAtStake(second)).isFalse();
        assertThat(transactions.lifeAtStake(third)).isTrue();

        // An attempt past the budget is admitted because it pays with a life (#449).
        AttemptEntity paidWithALife = open(challengeId, 3);
        assertThat(paidWithALife.getAttemptNumber()).isEqualTo(4);
        assertThat(paidWithALife.getEffectiveRetries()).isEqualTo(2);
        assertThat(transactions.lifeAtStake(paidWithALife)).isTrue();
        assertThat(normalSeries(challengeId)).hasSize(4);
    }

    @Test
    @DisplayName("A new academic version does not reset or raise the frozen allowance")
    void keepsTheFrozenAllowanceAcrossAcademicVersions() {
        ChallengeVersionEntity firstVersion = challenge(2);
        UUID challengeId = firstVersion.getChallengeId();
        ChallengeEntity challenge = challenges.findById(challengeId).orElseThrow();
        AttemptEntity first = open(challengeId, 2);
        close(first);

        ChallengeVersionEntity nextVersion = publishVersion(challengeId, 2, 5);
        challenge.setCurrentVersion(2);
        challenges.saveAndFlush(challenge);

        AttemptEntity second = open(challengeId, 5);
        assertThat(second.getChallengeVersionId()).isEqualTo(nextVersion.getId());
        assertThat(second.getEffectiveRetries()).isEqualTo(2);
        close(second);
        AttemptEntity third = open(challengeId, 5);
        assertThat(third.getEffectiveRetries()).isEqualTo(2);
        close(third);

        // The new version declares five retries, but the series already froze two: the fourth
        // attempt opens and pays with a life.
        AttemptEntity paidWithALife = open(challengeId, 5);
        assertThat(paidWithALife.getAttemptNumber()).isEqualTo(4);
        assertThat(paidWithALife.getEffectiveRetries()).isEqualTo(2);
        assertThat(transactions.lifeAtStake(paidWithALife)).isTrue();
        assertThat(normalSeries(challengeId)).hasSize(4);
    }

    @Test
    @DisplayName("An attempt past the frozen allowance keeps the numbering and stakes a life")
    void admitsAttemptsPastTheAllowanceWithALifeAtStake() {
        UUID challengeId = challenge(1).getChallengeId();

        AttemptEntity first = open(challengeId, 3);
        assertThat(transactions.lifeAtStake(first)).isFalse();
        close(first);
        AttemptEntity lastBudgeted = open(challengeId, 3);
        assertThat(transactions.lifeAtStake(lastBudgeted)).isTrue();
        close(lastBudgeted);

        AttemptEntity paidWithALife = open(challengeId, 3);
        assertThat(paidWithALife.getAttemptNumber()).isEqualTo(3);
        assertThat(paidWithALife.getEffectiveRetries()).isEqualTo(1);
        assertThat(transactions.lifeAtStake(paidWithALife)).isTrue();
    }

    @Test
    @DisplayName("Concurrent first openings persist one consistent frozen allowance")
    void concurrentFirstOpeningsPersistOneConsistentAllowance() throws Exception {
        UUID challengeId = challenge(4).getChallengeId();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<AttemptEntity> lowerCeiling = () -> {
                start.await();
                return open(challengeId, 1);
            };
            Callable<AttemptEntity> higherCeiling = () -> {
                start.await();
                return open(challengeId, 3);
            };
            List<Future<AttemptEntity>> futures = List.of(pool.submit(lowerCeiling), pool.submit(higherCeiling));
            start.countDown();
            List<Throwable> failures = new ArrayList<>();
            for (Future<AttemptEntity> future : futures) {
                try {
                    future.get(AWAIT_SECONDS, TimeUnit.SECONDS);
                } catch (ExecutionException failure) {
                    failures.add(failure.getCause());
                }
            }

            List<AttemptEntity> series = normalSeries(challengeId);
            assertThat(series).hasSize(1);
            AttemptEntity first = series.getFirst();
            assertThat(first.getEffectiveRetries()).isIn(1, 3);
            assertThat(failures).allSatisfy(failure ->
                    assertThat(failure).isInstanceOf(ActiveAttemptExistsException.class));

            close(first);
            AttemptEntity next = open(challengeId, 4);
            assertThat(next.getAttemptNumber()).isEqualTo(2);
            assertThat(next.getEffectiveRetries()).isEqualTo(first.getEffectiveRetries());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("A duplicate NORMAL number is rejected after a fast close between count and insert")
    void rejectsDuplicateNormalNumberAfterFastClose() throws Exception {
        UUID challengeId = challenge(4).getChallengeId();
        CountDownLatch firstOpenerBlocked = new CountDownLatch(1);
        CountDownLatch releaseFirstOpener = new CountDownLatch(1);
        AtomicBoolean gate = new AtomicBoolean(true);
        when(content.isConfirmed(any())).thenAnswer(invocation -> {
            if (gate.compareAndSet(true, false)) {
                firstOpenerBlocked.countDown();
                if (!releaseFirstOpener.await(AWAIT_SECONDS, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("First opener was not released");
                }
            }
            return true;
        });

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<AttemptEntity> blockedOpener = pool.submit(() -> open(challengeId, 1));
            assertThat(firstOpenerBlocked.await(AWAIT_SECONDS, TimeUnit.SECONDS)).isTrue();

            AttemptEntity committed = open(challengeId, 3);
            close(committed);

            releaseFirstOpener.countDown();
            assertThatThrownBy(() -> blockedOpener.get(AWAIT_SECONDS, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(ActiveAttemptExistsException.class);

            List<AttemptEntity> series = normalSeries(challengeId);
            assertThat(series).hasSize(1);
            AttemptEntity first = series.getFirst();
            assertThat(first.getAttemptNumber()).isEqualTo(1);
            assertThat(first.getEffectiveRetries()).isEqualTo(3);

            AttemptEntity second = open(challengeId, 4);
            assertThat(second.getAttemptNumber()).isEqualTo(2);
            assertThat(second.getEffectiveRetries()).isEqualTo(3);
        } finally {
            releaseFirstOpener.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("An annulled attempt returns its budget: the next opening reuses the number and Accounting gets CHALLENGE_ABORTED")
    void anAnnulledAttemptReturnsItsBudgetAndTheNextOpeningReusesTheNumber() {
        // The reported case: a challenge with no retries, whose only attempt is annulled by staff.
        UUID challengeId = challenge(0).getChallengeId();
        AttemptEntity first = open(challengeId, 3);
        assertThat(countBudget(challengeId)).isEqualTo(1);

        annulment.annul(challengeId, first.getId(), "Invalid submission",
                ClosurePerformer.staff(UUID.randomUUID(), false), TestOrganizations.TEST_ORGANIZATION);

        AttemptEntity annulled = attempts.findById(first.getId()).orElseThrow();
        assertThat(annulled.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(annulled.getCountsTowardBudget()).isFalse();
        assertThat(annulled.getStaffAnnulled()).isTrue();
        assertThat(outbox.findByAggregateId(first.getId())).singleElement().satisfies(event ->
                assertThat(event.getEventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_ABORTED));

        // The budget is back: the series has no consumed attempt and the opening is not refused.
        assertThat(countBudget(challengeId)).isZero();
        AttemptEntity reopened = open(challengeId, 3);
        assertThat(reopened.getAttemptNumber()).isEqualTo(first.getAttemptNumber());
        assertThat(reopened.getEffectiveRetries()).isZero();
        assertThat(countBudget(challengeId)).isEqualTo(1);
    }

    @Test
    @DisplayName("The grade summary counts an annulment applied through the use case")
    void gradeSummaryCountsAnAnnulmentAppliedThroughTheUseCase() {
        UUID challengeId = challenge(0).getChallengeId();
        AttemptEntity first = open(challengeId, 3);

        annulment.annul(challengeId, first.getId(), "Invalid submission",
                ClosurePerformer.staff(UUID.randomUUID(), false), TestOrganizations.TEST_ORGANIZATION);
        AttemptEntity reopened = open(challengeId, 3);

        CourseGradeSummaryResponse summary = grades.getCourseGradeSummary(
                UUID.randomUUID(), List.of("ROLE_ADMIN"), TestOrganizations.TEST_ORGANIZATION, COURSE,
                CourseGradeFilters.of(List.of(STUDENT), List.of(challengeId), List.of(challengeId), null, null));

        assertThat(reopened.getAttemptNumber()).isEqualTo(first.getAttemptNumber());
        assertThat(summary.challenges()).singleElement()
                .satisfies(challenge -> assertThat(challenge.annulledAttempts()).isEqualTo(1));
    }

    @Test
    void failedAsyncProvisioningDoesNotFreezeOrConsumeTheSeriesAllowance() {
        UUID challengeId = challenge(4).getChallengeId();
        AttemptEntity failed = open(challengeId, 1);
        failed.setCountsTowardBudget(Boolean.FALSE);
        failed.setStatus(AttemptStatus.FAILED);
        failed.setCompletedAt(CREATED_AT.plusMinutes(1));
        attempts.saveAndFlush(failed);

        AttemptEntity firstStarted = open(challengeId, 3);
        assertThat(firstStarted.getAttemptNumber()).isEqualTo(1);
        assertThat(firstStarted.getEffectiveRetries()).isEqualTo(3);
        close(firstStarted);

        AttemptEntity next = open(challengeId, 1);
        assertThat(next.getAttemptNumber()).isEqualTo(2);
        assertThat(next.getEffectiveRetries()).isEqualTo(3);
        assertThat(attempts.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION, STUDENT, challengeId, COURSE, ChallengeCategory.NORMAL))
                .isEqualTo(2);
    }

    private long countBudget(UUID challengeId) {
        return attempts.countBudgetAttempts(TestOrganizations.TEST_ORGANIZATION, STUDENT, challengeId, COURSE,
                ChallengeCategory.NORMAL);
    }

    @Test
    @DisplayName("The next-attempt stake predicts exactly what each later opening decides, without writing")
    void nextAttemptStakeMatchesTheOpening() {
        UUID challengeId = challenge(4).getChallengeId();

        for (int opened = 0; opened < 4; opened++) {
            NextAttemptStake predicted = stake(challengeId, null, 2);
            assertThat(normalSeries(challengeId)).hasSize(opened);
            AttemptEntity actual = open(challengeId, 2);
            assertThat(predicted).isEqualTo(new NextAttemptStake(
                    transactions.lifeAtStake(actual), actual.getAttemptNumber(), actual.getEffectiveRetries()));
            close(actual);
        }
        assertThat(stake(challengeId, null, 2)).isEqualTo(new NextAttemptStake(true, 5, 2));
    }

    @Test
    @DisplayName("The node retry override is capped by the cohort ceiling, before and after the first attempt")
    void nextAttemptStakeAppliesTheNodeOverride() {
        UUID challengeId = challenge(0).getChallengeId();

        assertThat(stake(challengeId, null, 3)).isEqualTo(new NextAttemptStake(true, 1, 0));
        assertThat(stake(challengeId, 5, 3)).isEqualTo(new NextAttemptStake(false, 1, 3));
        close(open(challengeId, 3));
        // The series froze no override (0 retries); a node override is recomputed on every opening.
        assertThat(stake(challengeId, null, 3)).isEqualTo(new NextAttemptStake(true, 2, 0));
        assertThat(stake(challengeId, 2, 3)).isEqualTo(new NextAttemptStake(false, 2, 2));
        assertThat(stake(challengeId, 1, 3)).isEqualTo(new NextAttemptStake(true, 2, 1));
    }

    @Test
    @DisplayName("An approved challenge stakes nothing and resuming an active attempt stakes no new life")
    void nextAttemptStakeForApprovedAndActiveAttempts() {
        UUID challengeId = challenge(0).getChallengeId();
        AttemptEntity first = open(challengeId, 3);
        assertThat(transactions.lifeAtStake(first)).isTrue();

        // The attempt that holds the student's last life is resumed, not opened again.
        assertThat(stake(challengeId, 5, 3)).isEqualTo(new NextAttemptStake(false, 1, 0));

        close(first);
        results.saveAndFlush(AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(first.getId())
                .status(AcademicResultStatus.PASSED).score(new BigDecimal("80"))
                .idempotencyKey(first.getId().toString()).createdBy(STUDENT).createdAt(CREATED_AT).build());

        assertThat(stake(challengeId, null, 3)).isEqualTo(new NextAttemptStake(false, 2, 0));
    }

    @Test
    @DisplayName("A legacy series without a frozen allowance has no prediction")
    void nextAttemptStakeIsEmptyForALegacySeries() {
        UUID challengeId = challenge(1).getChallengeId();
        AttemptEntity legacy = open(challengeId, 3);
        close(legacy);
        jdbc.update("UPDATE attempt SET effective_retries = NULL WHERE id = ?", legacy.getId());

        assertThat(stake(challengeId, null, 3)).isNull();
        assertThat(stake(challengeId, 2, 3)).isEqualTo(new NextAttemptStake(false, 2, 2));
    }

    @Test
    @DisplayName("Unknown, foreign and unpublished challenges have no prediction")
    void nextAttemptStakeIsEmptyForChallengesThatCannotOpen() {
        UUID draft = challenge(1).getChallengeId();
        ChallengeEntity unpublished = challenges.findById(draft).orElseThrow();
        unpublished.setStatus(ChallengeStatus.DRAFT);
        challenges.saveAndFlush(unpublished);
        UUID published = challenge(1).getChallengeId();

        assertThat(stake(UUID.randomUUID(), null, 3)).isNull();
        assertThat(stake(draft, null, 3)).isNull();
        assertThat(transactions.nextNormalAttemptStake(UUID.randomUUID(), STUDENT, COURSE, published,
                NodeCustomParameters.NONE, 3)).isEmpty();
    }

    private NextAttemptStake stake(UUID challengeId, Integer allowedRetries, int cohortCeiling) {
        return transactions.nextNormalAttemptStake(TestOrganizations.TEST_ORGANIZATION, STUDENT, COURSE, challengeId,
                new NodeCustomParameters(null, allowedRetries, null, false), cohortCeiling).orElse(null);
    }

    private AttemptEntity open(UUID challengeId, int cohortCeiling) {
        String snapshot = AttemptParameterFixtures.rewardSnapshot()
                .replace("\"maxRetries\":3", "\"maxRetries\":" + cohortCeiling);
        return provision(STUDENT, challengeId, COURSE, NODE, ChallengeCategory.NORMAL,
                new RewardSnapshotCapture.CapturedParameters(snapshot, cohortCeiling));
    }

    private void close(AttemptEntity attempt) {
        attempt.setStatus(AttemptStatus.COMPLETED);
        attempt.setCompletedAt(CREATED_AT.plusMinutes(1));
        attempts.saveAndFlush(attempt);
    }

    private List<AttemptEntity> normalSeries(UUID challengeId) {
        return attempts.findByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdOrderByAttemptNumberAsc(TestOrganizations.TEST_ORGANIZATION,
                        STUDENT, challengeId, COURSE).stream()
                .filter(row -> row.getCategory() == ChallengeCategory.NORMAL)
                .toList();
    }

    private ChallengeVersionEntity challenge(int retries) {
        UUID challengeId = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder().id(challengeId)
                .organizationId(TestOrganizations.TEST_ORGANIZATION).authorId(STUDENT)
                .type(ChallengeType.THEORETICAL).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdBy(STUDENT).createdAt(CREATED_AT).build();
        challenges.saveAndFlush(challenge);
        return publishVersion(challengeId, 1, retries);
    }

    private ChallengeVersionEntity publishVersion(UUID challengeId, int number, int retries) {
        return versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID())
                .challengeId(challengeId).versionNumber(number).title("Retry allowance")
                .difficulty(ChallengeDifficulty.MEDIUM).mandatory(true).retries(retries)
                .approvalThreshold(60).createdBy(STUDENT).createdAt(CREATED_AT).build());
    }

    private AttemptEntity provision(UUID studentId, UUID challengeId, UUID courseId, UUID nodeId,
            ChallengeCategory category, RewardSnapshotCapture.CapturedParameters captured) {
        return provision(studentId, challengeId, courseId, nodeId, category, captured, OpeningOverrides.NONE);
    }

    private AttemptEntity provision(UUID studentId, UUID challengeId, UUID courseId, UUID nodeId,
            ChallengeCategory category, RewardSnapshotCapture.CapturedParameters captured, OpeningOverrides overrides) {
        return transactions.saveProvisioning(new AttemptTarget(studentId, challengeId, courseId, nodeId),
                new AttemptOpeningKind(category, false), captured, overrides, false);
    }
}
