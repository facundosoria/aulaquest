package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Concurrency integration test verifying CA1 for US-9475 / Task #9541:
 * two instances running the goal closure sweep concurrently close each
 * overdue goal exactly once with a single winning instance via {@code @Version}.
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("Goal closure concurrency: single winning instance via @Version (CA1)")
class GoalClosureConcurrencyIntegrationTest {

    private static final String COURSE_ID = "COURSE_G11_CONCURRENCY";
    private static final String PROFESSOR_ID = "PROF_G11";
    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-17T15:00:00Z");
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final LocalDateTime NOW = LocalDateTime.ofInstant(FIXED_INSTANT, UTC);
    private static final long TIMEOUT_SECONDS = 10L;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalContributionRepository contributionRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Clock clock;
    private GoalClosureServiceImpl service;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(FIXED_INSTANT, UTC);
        ar.edu.utn.frc.tup.p4.clients.BankHoldClient bankHoldClient =
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.clients.BankHoldClient.class);
        ar.edu.utn.frc.tup.p4.services.GoalFailureNotificationTrigger notificationTrigger =
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.services.GoalFailureNotificationTrigger.class);
        service = new GoalClosureServiceImpl(
                goalRepository,
                contributionRepository,
                bankHoldClient,
                notificationTrigger,
                new TransactionTemplate(transactionManager),
                clock,
                org.mockito.Mockito.mock(GoalForfeitChargeCounter.class),
                org.mockito.Mockito.mock(GoalContributorsResourceSignal.class),
                50
        );
    }

    @AfterEach
    void tearDown() {
        contributionRepository.deleteAll();
        goalRepository.deleteAll();
    }

    private GoalEntity buildOverdueGoal(String title) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalRef(UUID.randomUUID())
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .title(title)
                .description("Goal for closure concurrency test")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Punto extra")
                .targetAmount(new BigDecimal("1000.00"))
                .committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO)
                .contributorsCount(0)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(NOW.minusMinutes(10))
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build();
    }

    @Test
    @DisplayName("two concurrent sweep executions close the goal exactly once without error")
    void concurrentSweeps_shouldCloseGoalExactlyOnce_andSkipConflictWithoutError() throws Exception {
        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        Long goalId = txTemplate.execute(status -> {
            GoalEntity saved = goalRepository.saveAndFlush(buildOverdueGoal("Concurrency Goal"));
            return saved.getId();
        });
        assertNotNull(goalId);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch startGate = new CountDownLatch(1);

        Callable<Boolean> instance1 = () -> {
            startGate.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            service.closeOverdueGoals();
            return true;
        };

        Callable<Boolean> instance2 = () -> {
            startGate.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            service.closeOverdueGoals();
            return true;
        };

        Future<Boolean> f1 = pool.submit(instance1);
        Future<Boolean> f2 = pool.submit(instance2);

        startGate.countDown();

        assertTrue(f1.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        assertTrue(f2.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        pool.shutdown();

        GoalEntity reloaded = goalRepository.findById(goalId).orElseThrow();
        assertEquals(GoalStatus.FAILED, reloaded.getStatus());
        assertEquals(1L, reloaded.getVersion());
    }
}
