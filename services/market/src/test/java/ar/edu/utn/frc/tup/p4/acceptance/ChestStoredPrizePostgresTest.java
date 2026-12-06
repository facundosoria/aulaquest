package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.LongConsumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;

/**
 * The scenarios of {@link ChestStoredPrizeAcceptanceTest} on PostgreSQL, plus the race between the
 * confirmation deadline job and a late {@code HOLD_CONFIRMED} on the same chest order (US-12004 T05 /
 * Task #12020): the order ends {@code CONFIRMED} once, with one life event at most, and the same draw.
 */
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("US-12004 T05: reintentos y conciliación de órdenes de cofre, en PostgreSQL")
class ChestStoredPrizePostgresTest extends ChestStoredPrizeAcceptanceTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    /** Times each race runs, so the two paths really meet. */
    private static final int ROUNDS = 5;

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
    }

    @Test
    @DisplayName("Deadline y HOLD_CONFIRMED a la vez sobre una vida: CONFIRMED una vez y un solo LIFE_PURCHASE_CONFIRMED")
    void deadlineAndLateConfirmationOfALife_should_confirmOnce() throws Exception {
        String course = course("sp-pg-life");
        long chestId = publishedChest(course, rarePrize(lifeOffer(course, 2), "COMMON"));
        race(course, chestId, "life", 1);
    }

    @Test
    @DisplayName("Deadline y HOLD_CONFIRMED a la vez sobre un equipamiento: CONFIRMED una vez, sin evento de vida")
    void deadlineAndLateConfirmationOfEquipment_should_confirmOnce() throws Exception {
        String course = course("sp-pg-item");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        race(course, chestId, "item", 0);
    }

    @Test
    @DisplayName("QA: dos réplicas corren el deadline a la vez sobre una vida: CONFIRMED una vez y un solo LIFE_PURCHASE_CONFIRMED")
    void twoDeadlineJobsAtOnce_should_confirmTheLifeOnce() throws Exception {
        String course = course("sp-pg-2job");
        long chestId = publishedChest(course, rarePrize(lifeOffer(course, 2), "COMMON"));
        race(course, chestId, "2job", 1, orderId -> confirmationDeadlineService.rollBackOverdueOrders());
    }

    private void race(String course, long chestId, String name, int lifeEvents) throws Exception {
        race(course, chestId, name, lifeEvents,
                orderId -> holdEventHandler.handle(holdConfirmed(orderId, UUID.randomUUID())));
    }

    private void race(String course, long chestId, String name, int lifeEvents,
                      LongConsumer second) throws Exception {
        List<Long> orders = new ArrayList<>();
        List<ChestOrderDrawEntity> draws = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            long orderId = provisionedOrder(course, chestId, "k-sp-pg-" + name + "-" + round);
            orders.add(orderId);
            draws.add(drawOf(orderId));
            stubBank(orderId, BankHoldStatus.COMMITTED);
        }
        clearInvocations(drawer);

        List<Throwable> failures = new CopyOnWriteArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (long orderId : orders) {
                CountDownLatch start = new CountDownLatch(1);
                Future<?> job = pool.submit(() -> run(start, failures, confirmationDeadlineService::rollBackOverdueOrders));
                Future<?> event = pool.submit(() -> run(start, failures, () -> second.accept(orderId)));
                start.countDown();
                job.get(30, TimeUnit.SECONDS);
                event.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(failures).as("failures other than the optimistic lock of the loser").isEmpty();
        for (int round = 0; round < ROUNDS; round++) {
            long orderId = orders.get(round);
            tickUntil(confirmationDeadlineService::rollBackOverdueOrders, orderId, OrderStatus.CONFIRMED);
            assertThat(events(orderId, "LIFE_PURCHASE_CONFIRMED")).as("life events of %s", orderId)
                    .hasSize(lifeEvents);
            assertThat(events(orderId, "PURCHASE_CONFIRMED")).as("notices of %s", orderId).hasSize(1);
            assertDrawUnchanged(orderId, draws.get(round));
        }
    }

    private static void run(CountDownLatch start, List<Throwable> failures, Runnable action) {
        try {
            start.await();
            action.run();
        } catch (ObjectOptimisticLockingFailureException ex) {
            // The loser of the race: the winner already moved the order.
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            failures.add(ex);
        } catch (RuntimeException ex) {
            failures.add(ex);
        }
    }
}
