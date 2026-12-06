package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.persistence.OptimisticLockException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CA4 optimistic locking concurrency tests across TWO REAL TRANSACTIONS on the
 * same collective goal and contribution entities (US-9464 T06 / Task-9490).
 *
 * <p>Both transactions read version {@code N} concurrently. The first transaction
 * updates and commits successfully (incrementing version to {@code N+1}). The
 * second transaction attempts to commit its stale update and fails with
 * {@link ObjectOptimisticLockingFailureException} (or {@link OptimisticLockException}),
 * leaving the row with the first transaction's update intact. Interleaved
 * deterministically via {@link CountDownLatch} synchronization without sleeps
 * or race conditions, mirroring {@link OfferStockConcurrencyTest}.</p>
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("Goal model optimistic locking across two transactions (US-9464 T06 / CA4)")
class GoalModelOptimisticLockingTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String PROFESSOR_ID = "PROF_2026";
    private static final LocalDateTime CLOSES_AT = LocalDateTime.of(2026, 12, 31, 23, 59);
    private static final long TIMEOUT_SECONDS = 10L;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalContributionRepository contributionRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @AfterEach
    void cleanUp() {
        contributionRepository.deleteAll();
        goalRepository.deleteAll();
    }

    private static BigDecimal bd(long val) {
        return BigDecimal.valueOf(val).setScale(GoalEntity.PRICE_SCALE, RoundingMode.HALF_UP);
    }

    private GoalEntity buildOpenGoal(String title, long targetAmount) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .title(title)
                .description("Goal for optimistic lock test")
                .benefitType(GoalBenefitType.ITEM)
                .itemType(ItemType.SHIELD)
                .itemName("Escudo test")
                .targetAmount(bd(targetAmount))
                .committedAmount(bd(0))
                .confirmedAmount(bd(0))
                .contributorsCount(0)
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(bd(50))
                .maxPerStudent(bd(500))
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(CLOSES_AT)
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build();
    }

    private GoalContributionEntity buildContribution(
            Long goalId, String studentId, long confirmed, long pending) {
        return GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .studentId(studentId)
                .confirmedAmount(bd(confirmed))
                .pendingAmount(bd(pending))
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
    }

    @Test
    @DisplayName("Two concurrent transactions update the same GoalEntity: first commits, second fails with "
            + "ObjectOptimisticLockingFailureException, row retains first update")
    void concurrentGoalUpdates_shouldThrowOptimisticLockException_andRetainFirstCommit() throws Exception {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        Long goalId = transactionTemplate.execute(status -> {
            GoalEntity saved = goalRepository.saveAndFlush(buildOpenGoal("Original Title", 1000));
            return saved.getId();
        });
        assertNotNull(goalId);

        CountDownLatch bothRead = new CountDownLatch(2);
        CountDownLatch tx1Committed = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        Callable<Boolean> tx1 = () -> {
            TransactionTemplate tt = new TransactionTemplate(transactionManager);
            Boolean result = tt.execute(status -> {
                GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
                assertEquals(0L, goal.getVersion());
                bothRead.countDown();
                awaitLatch(bothRead);

                goal.setTitle("Updated by Tx1");
                goalRepository.saveAndFlush(goal);
                return true;
            });
            tx1Committed.countDown();
            return result;
        };

        Callable<Boolean> tx2 = () -> {
            TransactionTemplate tt = new TransactionTemplate(transactionManager);
            return tt.execute(status -> {
                GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
                assertEquals(0L, goal.getVersion());
                bothRead.countDown();
                awaitLatch(bothRead);

                // Wait until Tx1 commits its version change
                awaitLatch(tx1Committed);

                goal.setTitle("Updated by Tx2 (should conflict)");
                goalRepository.saveAndFlush(goal);
                return true;
            });
        };

        try {
            Future<Boolean> future1 = pool.submit(tx1);
            Future<Boolean> future2 = pool.submit(tx2);

            assertTrue(future1.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));

            ExecutionException ex = assertThrows(ExecutionException.class,
                    () -> future2.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertTrue(isOptimisticLockException(ex.getCause()),
                    "Expected ObjectOptimisticLockingFailureException or OptimisticLockException, but was: "
                            + ex.getCause());

            // Verify row retains first transaction's update and version incremented to 1
            transactionTemplate.executeWithoutResult(status -> {
                GoalEntity reloaded = goalRepository.findById(goalId).orElseThrow();
                assertEquals("Updated by Tx1", reloaded.getTitle());
                assertEquals(1L, reloaded.getVersion());
            });
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Two concurrent transactions transition GoalEntity status: first moves to SETTLING, "
            + "second fails with ObjectOptimisticLockingFailureException, status remains SETTLING")
    void concurrentGoalStatusTransitions_shouldEnforceOptimisticLock() throws Exception {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        Long goalId = transactionTemplate.execute(status -> {
            GoalEntity saved = goalRepository.saveAndFlush(buildOpenGoal("State Transition Goal", 500));
            return saved.getId();
        });
        assertNotNull(goalId);

        CountDownLatch bothRead = new CountDownLatch(2);
        CountDownLatch tx1Committed = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        Callable<Boolean> tx1 = () -> {
            TransactionTemplate tt = new TransactionTemplate(transactionManager);
            Boolean result = tt.execute(status -> {
                GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
                assertEquals(0L, goal.getVersion());
                bothRead.countDown();
                awaitLatch(bothRead);

                goal.startSettling();
                goalRepository.saveAndFlush(goal);
                return true;
            });
            tx1Committed.countDown();
            return result;
        };

        Callable<Boolean> tx2 = () -> {
            TransactionTemplate tt = new TransactionTemplate(transactionManager);
            return tt.execute(status -> {
                GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
                assertEquals(0L, goal.getVersion());
                bothRead.countDown();
                awaitLatch(bothRead);

                awaitLatch(tx1Committed);

                goal.cancel();
                goalRepository.saveAndFlush(goal);
                return true;
            });
        };

        try {
            Future<Boolean> future1 = pool.submit(tx1);
            Future<Boolean> future2 = pool.submit(tx2);

            assertTrue(future1.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));

            ExecutionException ex = assertThrows(ExecutionException.class,
                    () -> future2.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertTrue(isOptimisticLockException(ex.getCause()),
                    "Expected optimistic lock exception on Tx2, but was: " + ex.getCause());

            transactionTemplate.executeWithoutResult(status -> {
                GoalEntity reloaded = goalRepository.findById(goalId).orElseThrow();
                assertEquals(GoalStatus.SETTLING, reloaded.getStatus());
                assertEquals(1L, reloaded.getVersion());
            });
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Two concurrent transactions update the same GoalContributionEntity: first commits, "
            + "second fails with ObjectOptimisticLockingFailureException, row retains first update")
    void concurrentContributionUpdates_shouldThrowOptimisticLockException_andRetainFirstCommit() throws Exception {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        Long contributionId = transactionTemplate.execute(status -> {
            GoalEntity goal = goalRepository.saveAndFlush(buildOpenGoal("Contribution Goal", 1000));
            GoalContributionEntity contribution = contributionRepository.saveAndFlush(
                    buildContribution(goal.getId(), "student-ca4-1", 100, 0));
            return contribution.getId();
        });
        assertNotNull(contributionId);

        CountDownLatch bothRead = new CountDownLatch(2);
        CountDownLatch tx1Committed = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        Callable<Boolean> tx1 = () -> {
            TransactionTemplate tt = new TransactionTemplate(transactionManager);
            Boolean result = tt.execute(status -> {
                GoalContributionEntity contribution = contributionRepository.findById(contributionId).orElseThrow();
                assertEquals(0L, contribution.getVersion());
                bothRead.countDown();
                awaitLatch(bothRead);

                contribution.requestIncrease(bd(50));
                contributionRepository.saveAndFlush(contribution);
                return true;
            });
            tx1Committed.countDown();
            return result;
        };

        Callable<Boolean> tx2 = () -> {
            TransactionTemplate tt = new TransactionTemplate(transactionManager);
            return tt.execute(status -> {
                GoalContributionEntity contribution = contributionRepository.findById(contributionId).orElseThrow();
                assertEquals(0L, contribution.getVersion());
                bothRead.countDown();
                awaitLatch(bothRead);

                awaitLatch(tx1Committed);

                contribution.requestIncrease(bd(100));
                contributionRepository.saveAndFlush(contribution);
                return true;
            });
        };

        try {
            Future<Boolean> future1 = pool.submit(tx1);
            Future<Boolean> future2 = pool.submit(tx2);

            assertTrue(future1.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));

            ExecutionException ex = assertThrows(ExecutionException.class,
                    () -> future2.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertTrue(isOptimisticLockException(ex.getCause()),
                    "Expected optimistic lock exception on Tx2, but was: " + ex.getCause());

            transactionTemplate.executeWithoutResult(status -> {
                GoalContributionEntity reloaded = contributionRepository.findById(contributionId).orElseThrow();
                assertEquals(GoalContributionStatus.INCREASE_REQUESTED, reloaded.getStatus());
                assertEquals(bd(100), reloaded.getConfirmedAmount());
                assertEquals(bd(50), reloaded.getPendingAmount());
                assertEquals(1L, reloaded.getVersion());
            });
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Two saves with the same version on GoalEntity throws ObjectOptimisticLockingFailureException (Taiga #9490)")
    void twoSavesWithSameVersion_shouldThrowObjectOptimisticLockingFailureException() {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        Long goalId = transactionTemplate.execute(status -> {
            GoalEntity saved = goalRepository.saveAndFlush(buildOpenGoal("Single Thread Collision", 1000));
            return saved.getId();
        });
        assertNotNull(goalId);

        // First save advances version from 0 to 1
        transactionTemplate.executeWithoutResult(status -> {
            GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
            assertEquals(0L, goal.getVersion());
            goal.setTitle("Updated by First Save");
            goalRepository.saveAndFlush(goal);
        });

        // Second save using stale version 0 fails with ObjectOptimisticLockingFailureException
        assertThrows(ObjectOptimisticLockingFailureException.class, () -> {
            transactionTemplate.executeWithoutResult(status -> {
                GoalEntity stale = goalRepository.findById(goalId).orElseThrow();
                GoalEntity collision = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                        .id(stale.getId())
                        .goalRef(stale.getGoalRef())
                        .courseId(stale.getCourseId())
                        .professorId(stale.getProfessorId())
                        .title("Stale Collision Title")
                        .benefitType(stale.getBenefitType())
                        .targetAmount(stale.getTargetAmount())
                        .committedAmount(stale.getCommittedAmount())
                        .confirmedAmount(stale.getConfirmedAmount())
                        .contributorsCount(stale.getContributorsCount())
                        .contributionMode(stale.getContributionMode())
                        .onFailure(stale.getOnFailure())
                        .closesAt(stale.getClosesAt())
                        .status(stale.getStatus())
                        .deleted(stale.getDeleted())
                        .createdAt(stale.getCreatedAt())
                        .updatedAt(stale.getUpdatedAt())
                        .version(0L) // Stale version
                        .build();
                goalRepository.saveAndFlush(collision);
            });
        });
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            boolean completed = latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertTrue(completed, "Timed out waiting for latch synchronization");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for latch", ex);
        }
    }

    private static boolean isOptimisticLockException(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof ObjectOptimisticLockingFailureException
                    || current instanceof OptimisticLockException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
