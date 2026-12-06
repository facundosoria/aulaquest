package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the Definition of Done of US-5219 / Task-5224:
 * Two concurrent inserts sharing an {@code idempotencyKey} by the same student
 * must resolve to exactly one committed order. Two concurrent inserts by
 * different students sharing an {@code idempotencyKey} must both commit.
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class OrderIdempotencyConcurrencyTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String SHARED_KEY = "same-key";
    private static final int WORKER_COUNT = 2;
    private static final long TIMEOUT_SECONDS = 10L;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @AfterEach
    void cleanUp() {
        orderRepository.deleteAll();
    }

    private OrderEntity buildOrder(String studentId) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(studentId)
                .offerId(1L)
                .appliedPrice(new BigDecimal("10"))
                .status(OrderStatus.CREATED)
                .idempotencyKey(SHARED_KEY)
                .build();
    }

    @RepeatedTest(5)
    @DisplayName("Two concurrent inserts with the same idempotencyKey and SAME student: exactly one commits")
    void concurrentInserts_shouldCommitExactlyOne_whenKeyAndStudentAreShared() throws Exception {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(WORKER_COUNT);

        Callable<Boolean> insert = () -> {
            start.await();
            try {
                transactionTemplate.executeWithoutResult(status ->
                        orderRepository.saveAndFlush(buildOrder("student-fixed-123")));
                return true;
            } catch (DataAccessException ex) {
                return false;
            }
        };

        List<Future<Boolean>> futures = new ArrayList<>(WORKER_COUNT);
        try {
            for (int i = 0; i < WORKER_COUNT; i++) {
                futures.add(pool.submit(insert));
            }
            start.countDown();

            List<Boolean> results = new ArrayList<>(WORKER_COUNT);
            for (Future<Boolean> future : futures) {
                results.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }

            assertEquals(1, results.stream().filter(Boolean::booleanValue).count());
            assertEquals(1, orderRepository.count());
        } finally {
            pool.shutdownNow();
        }
    }

    @RepeatedTest(5)
    @DisplayName("Two concurrent inserts with the same idempotencyKey across DIFFERENT students: both commit")
    void concurrentInserts_shouldCommitBoth_whenKeyIsSharedAcrossDifferentStudents() throws Exception {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(WORKER_COUNT);

        Callable<Boolean> insert = () -> {
            start.await();
            try {
                transactionTemplate.executeWithoutResult(status ->
                        orderRepository.saveAndFlush(buildOrder("student-" + Thread.currentThread().getId())));
                return true;
            } catch (DataAccessException ex) {
                return false;
            }
        };

        List<Future<Boolean>> futures = new ArrayList<>(WORKER_COUNT);
        try {
            for (int i = 0; i < WORKER_COUNT; i++) {
                futures.add(pool.submit(insert));
            }
            start.countDown();

            List<Boolean> results = new ArrayList<>(WORKER_COUNT);
            for (Future<Boolean> future : futures) {
                results.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }

            assertEquals(2, results.stream().filter(Boolean::booleanValue).count());
            assertEquals(2, orderRepository.count());
        } finally {
            pool.shutdownNow();
        }
    }
}
