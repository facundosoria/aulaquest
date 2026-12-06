package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import org.springframework.jdbc.core.JdbcTemplate;
import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Database-backed concurrency and offline reconciliation checks for US-5207. */
@SpringBootTest
class StoreRulesConcurrencyTest {

    private static final String COURSE = "STORE_RULES_RACES";

    @Autowired
    private CourseCatalogOfferRepository offers;
    @Autowired
    private OrderRepository orders;
    @Autowired
    private OrderConfirmationService confirmation;
    @Autowired
    private CourseCatalogManageService management;
    @Autowired
    private OfferStockService stock;
    @Autowired
    private TransactionTemplate transactions;
    @Autowired
    private DataSource dataSource;
    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }

    @Test
    void reconciliationPreflightListsRealCapacityDeficitsBeforeAnyWrites() throws Exception {
        ClassPathResource preflight = new ClassPathResource("db/manual/US5207__preflight_store_rules.sql");
        assertThat(preflight.exists()).isTrue();
        String query = preflight.getContentAsString(StandardCharsets.UTF_8);
        CourseCatalogOfferEntity invalid = offer(1, 1);
        order(invalid.getId(), OrderStatus.CONFIRMED);
        order(invalid.getId(), OrderStatus.HOLD_REQUESTED);
        CourseCatalogOfferEntity valid = offer(3, 3);
        order(valid.getId(), OrderStatus.CONFIRMED);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForList(query.replace("ORDER BY offer_id;",
                "AND offer_id = " + valid.getId() + " ORDER BY offer_id;"))).isEmpty();
        var rows = jdbc.queryForList(query);
        assertThat(rows).anySatisfy(row -> {
            assertThat(((Number) row.get("offer_id")).longValue()).isEqualTo(invalid.getId());
            assertThat(((Number) row.get("confirmed_count")).longValue()).isEqualTo(1);
            assertThat(((Number) row.get("reserved_count")).longValue()).isEqualTo(1);
            assertThat(((Number) row.get("capacity_deficit")).longValue()).isEqualTo(1);
        });
        assertThat(rows).noneSatisfy(row ->
                assertThat(((Number) row.get("offer_id")).longValue()).isEqualTo(valid.getId()));
        assertThat(offers.findById(invalid.getId()).orElseThrow().getUnitsSold()).isZero();
    }

    @Test
    void simultaneousDifferentConfirmationsDoNotLoseSoldUnits() throws Exception {
        CourseCatalogOfferEntity offer = offer(2, 0);
        Long first = order(offer.getId(), OrderStatus.ITEM_PROVISIONED);
        Long second = order(offer.getId(), OrderStatus.ITEM_PROVISIONED);
        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<Void> a = confirmAsync(first, start);
        CompletableFuture<Void> b = confirmAsync(second, start);
        start.countDown();
        CompletableFuture.allOf(a, b).get(15, TimeUnit.SECONDS);
        CourseCatalogOfferEntity result = offers.findById(offer.getId()).orElseThrow();
        assertThat(result.getUnitsSold()).isEqualTo(2);
        assertThat(result.getAvailableStock()).isZero();
    }

    @Test
    void concurrentDuplicateConfirmationCountsOnlyOneSale() throws Exception {
        CourseCatalogOfferEntity offer = offer(1, 0);
        Long orderId = order(offer.getId(), OrderStatus.ITEM_PROVISIONED);
        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<Void> a = confirmAsync(orderId, start);
        CompletableFuture<Void> b = confirmAsync(orderId, start);
        start.countDown();
        CompletableFuture.allOf(a, b).get(15, TimeUnit.SECONDS);
        assertThat(offers.findById(offer.getId()).orElseThrow().getUnitsSold()).isEqualTo(1);
    }

    @Test
    void editWaitsForPurchaseReservationAndPreservesIt() throws Exception {
        CourseCatalogOfferEntity offer = offer(1, 1);
        CountDownLatch reserved = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        CompletableFuture<Void> purchase = CompletableFuture.runAsync(() -> transactions.executeWithoutResult(tx -> {
            CourseCatalogOfferEntity locked = offers.findForUpdate(TestOrganizations.ORG_A, offer.getId(), COURSE).orElseThrow();
            stock.reserveIfFinite(locked);
            order(offer.getId(), OrderStatus.HOLD_REQUESTED);
            reserved.countDown();
            await(commit);
        }));
        assertThat(reserved.await(10, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<Void> edit = CompletableFuture.runAsync(() -> management.updateOffer(TestOrganizations.ORG_A, COURSE, offer.getId(),
                CatalogOfferUpdateDto.builder().totalStock(2).build(), "201", java.util.Set.of(ar.edu.utn.frc.tup.p4.models.enums.UserRole.PROFESSOR)));
        commit.countDown();
        CompletableFuture.allOf(purchase, edit).get(15, TimeUnit.SECONDS);
        CourseCatalogOfferEntity result = offers.findById(offer.getId()).orElseThrow();
        assertThat(result.getTotalStock()).isEqualTo(2);
        assertThat(result.getAvailableStock()).isEqualTo(1);
    }

    @Test
    void statusEditCannotOverwriteConcurrentSoldIncrement() throws Exception {
        CourseCatalogOfferEntity offer = offer(1, 0);
        Long orderId = order(offer.getId(), OrderStatus.ITEM_PROVISIONED);
        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<Void> sale = confirmAsync(orderId, start);
        CompletableFuture<Void> edit = CompletableFuture.runAsync(() -> {
            await(start);
            management.updateOffer(TestOrganizations.ORG_A, COURSE, offer.getId(),
                    CatalogOfferUpdateDto.builder().active(false).build(), "201", java.util.Set.of(ar.edu.utn.frc.tup.p4.models.enums.UserRole.PROFESSOR));
        });
        start.countDown();
        CompletableFuture.allOf(sale, edit).get(15, TimeUnit.SECONDS);
        CourseCatalogOfferEntity result = offers.findById(offer.getId()).orElseThrow();
        assertThat(result.getUnitsSold()).isEqualTo(1);
        assertThat(result.getActive()).isFalse();
    }

    @Test
    void reconciliationIsIdempotentCountsConfirmedOnlyAndKeepsReservations() {
        CourseCatalogOfferEntity offer = offer(10, 10);
        offer.setDeleted(true);
        offers.saveAndFlush(offer);
        Long confirmed = order(offer.getId(), OrderStatus.CONFIRMED);
        OrderEntity historical = orders.findById(confirmed).orElseThrow();
        historical.setDeleted(true);
        orders.saveAndFlush(historical);
        order(offer.getId(), OrderStatus.HOLD_REQUESTED);
        order(offer.getId(), OrderStatus.EXPIRED);
        Long quarantinedId = order(offer.getId(), OrderStatus.ITEM_PROVISIONED);
        OrderEntity quarantined = orders.findById(quarantinedId).orElseThrow();
        quarantined.cancel(OrderCancellationReason.HOLD_NOT_SETTLED);
        orders.saveAndFlush(quarantined);
        ClassPathResource script = new ClassPathResource("db/manual/US5207__reconcile_store_rules.sql");
        assertThat(script.exists()).isTrue();
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator(script);
        populator.execute(dataSource);
        populator.execute(dataSource);
        CourseCatalogOfferEntity result = offers.findById(offer.getId()).orElseThrow();
        assertThat(result.getUnitsSold()).isEqualTo(1);
        assertThat(result.getAvailableStock()).isEqualTo(7);
        assertThat(result.isEffectivelyActive()).isFalse();
        assertThat(result.getDeleted()).isTrue();
        assertThat(orders.findById(confirmed)).isPresent();
    }

    @Test
    void releaseCannotRegenerateSoldInventoryAndRepeatIsBlocked() {
        CourseCatalogOfferEntity offer = offer(10, 7);
        offer.setUnitsSold(3);
        offers.saveAndFlush(offer);
        transactions.executeWithoutResult(tx -> assertThat(offers.incrementAvailableStock(offer.getId())).isZero());
        assertThat(offers.findById(offer.getId()).orElseThrow().getAvailableStock()).isEqualTo(7);
        offer.setAvailableStock(6);
        offers.saveAndFlush(offer);
        transactions.executeWithoutResult(tx -> assertThat(offers.incrementAvailableStock(offer.getId())).isEqualTo(1));
        transactions.executeWithoutResult(tx -> assertThat(offers.incrementAvailableStock(offer.getId())).isZero());
        assertThat(offers.findById(offer.getId()).orElseThrow().getAvailableStock()).isEqualTo(7);
    }

    @Test
    void releaseFailsClosedForUnlimitedOrMissingAvailableStock() {
        CourseCatalogOfferEntity offer = offer(10, 7);
        offer.setAvailableStock(null);
        offers.saveAndFlush(offer);
        transactions.executeWithoutResult(tx -> assertThat(offers.incrementAvailableStock(offer.getId())).isZero());
        offer.setAvailableStock(7);
        offer.setTotalStock(null);
        offers.saveAndFlush(offer);
        transactions.executeWithoutResult(tx -> assertThat(offers.incrementAvailableStock(offer.getId())).isZero());
    }

    @Test
    void preflightCountsQuarantinesWithoutFiniteReservationIds() throws Exception {
        CourseCatalogOfferEntity offer = offer(1, 1);
        order(offer.getId(), OrderStatus.CONFIRMED);
        Long id = order(offer.getId(), OrderStatus.ITEM_PROVISIONED);
        OrderEntity quarantined = orders.findById(id).orElseThrow();
        quarantined.setStockReservationId(null);
        quarantined.cancel(OrderCancellationReason.HOLD_NOT_SETTLED);
        orders.saveAndFlush(quarantined);
        var preflight = new ClassPathResource("db/manual/US5207__preflight_store_rules.sql");
        var rows = new JdbcTemplate(dataSource).queryForList(preflight.getContentAsString(StandardCharsets.UTF_8));
        assertThat(rows).anySatisfy(row -> {
            assertThat(((Number) row.get("offer_id")).longValue()).isEqualTo(offer.getId());
            assertThat(((Number) row.get("reserved_count")).longValue()).isEqualTo(1);
            assertThat(((Number) row.get("capacity_deficit")).longValue()).isEqualTo(1);
        });
    }

    private CompletableFuture<Void> confirmAsync(Long orderId, CountDownLatch start) {
        return CompletableFuture.runAsync(() -> {
            await(start);
            try {
                confirmation.applyConfirmResult(orderId, new BankHoldConfirmResultDto.Confirmed(BigDecimal.TEN));
            } catch (ObjectOptimisticLockingFailureException duplicate) {
                // The losing duplicate rolls its sale increment back; redelivery observes CONFIRMED.
                assertThat(orders.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CONFIRMED);
            }
        });
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for concurrent transaction");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    private CourseCatalogOfferEntity offer(int total, int available) {
        return offers.saveAndFlush(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).courseId(COURSE).templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD).customName("Race " + UUID.randomUUID()).coinPrice(10)
                .totalStock(total).availableStock(available).unitsSold(0).active(true).deleted(false).charges(1).build());
    }

    private Long order(Long offerId, OrderStatus status) {
        return orders.saveAndFlush(OrderEntity.builder().organizationId(TestOrganizations.ORG_A).courseId(COURSE).studentId("student")
                .offerId(offerId).itemType(ItemType.SHIELD).appliedPrice(BigDecimal.TEN).status(status)
                .stockReservationId("reserve-" + UUID.randomUUID()).idempotencyKey(UUID.randomUUID().toString())
                .deleted(false).build()).getId();
    }
}
