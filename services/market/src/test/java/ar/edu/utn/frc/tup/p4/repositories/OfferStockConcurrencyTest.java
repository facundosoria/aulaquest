package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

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
 * Verifies the `sdd-verify` gap closure's concurrency safety (Phase 11, US-138
 * T03 DoD): two concurrent callers racing to decrement the same offer's
 * {@code availableStock == 1} must resolve to exactly one successful
 * reservation, enforced by the atomic {@code UPDATE ... WHERE availableStock
 * > 0} query, not by application code. Mirrors
 * {@link OrderIdempotencyConcurrencyTest}'s pattern.
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class OfferStockConcurrencyTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final int WORKER_COUNT = 2;
    private static final long TIMEOUT_SECONDS = 10L;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Long offerId;

    @BeforeEach
    void setUp() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(350)
                .availableStock(1)
                .active(true)
                .deleted(false)
                .build();
        offerId = offerRepository.saveAndFlush(offer).getId();
    }

    @RepeatedTest(5)
    @DisplayName("Two concurrent decrements on availableStock=1: exactly one affects a row, "
            + "final availableStock is 0, never negative")
    void concurrentDecrements_shouldAffectExactlyOneRow_whenStockIsOne() throws Exception {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(WORKER_COUNT);

        Callable<Integer> decrement = () -> {
            start.await();
            return transactionTemplate.execute(status -> offerRepository.decrementAvailableStock(offerId));
        };

        List<Future<Integer>> futures = new ArrayList<>(WORKER_COUNT);
        try {
            for (int i = 0; i < WORKER_COUNT; i++) {
                futures.add(pool.submit(decrement));
            }
            start.countDown();

            List<Integer> results = new ArrayList<>(WORKER_COUNT);
            for (Future<Integer> future : futures) {
                results.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }

            assertEquals(1, results.stream().filter(rows -> rows == 1).count());
            assertEquals(1, results.stream().filter(rows -> rows == 0).count());

            CourseCatalogOfferEntity reloaded = offerRepository.findById(offerId).orElseThrow();
            assertEquals(0, reloaded.getAvailableStock());
        } finally {
            pool.shutdownNow();
        }
    }
}
