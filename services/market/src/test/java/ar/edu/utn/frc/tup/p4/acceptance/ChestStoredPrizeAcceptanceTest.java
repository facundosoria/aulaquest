package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditedEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.services.BankHoldReconciliationService;
import ar.edu.utn.frc.tup.p4.services.ConfirmationDeadlineService;
import ar.edu.utn.frc.tup.p4.services.HoldRequestTimeoutService;
import ar.edu.utn.frc.tup.p4.services.impl.ChestDrawer;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Retries, reconciliations and repeated events of a chest order read the stored draw and never draw
 * again (US-12004 T05 / Task #12020, DEC-032, BDD 2). Every scenario takes the draw before the
 * action, changes the chest and its prizes so a path that read them would see something else, and
 * checks afterwards that the draw is the same row and that {@link ChestDrawer} was not called.
 *
 * <p>Banco's hold query is a Mockito bean: the mock query client answers with an order id taken
 * from the hold id, which the reconciliation of an {@code ITEM_PROVISIONED} order rejects by
 * identity. With no stub it answers {@code null}, which leaves an order unresolved.</p>
 */
@DisplayName("US-12004 T05: reintentos y conciliación de órdenes de cofre con el premio guardado")
class ChestStoredPrizeAcceptanceTest extends ChestSagaAcceptanceSupport {

    /** Order type Banco answers for a purchase hold. */
    private static final String HOLD_ORDER_TYPE = "DIRECT_PURCHASE";

    /** Producer of Banco's and Accounting's events. */
    protected static final String ACCOUNTING = "accounting-service";

    /** Ticks a job may need to reach an order behind other tests' leftovers. */
    private static final int MAX_TICKS = 30;

    /** Student whose hold confirmation Banco never answers: the order stays {@code ITEM_PROVISIONED}. */
    protected static final String CONFIRM_PENDING = MockBankHoldClient.CONFIRM_UNAVAILABLE_STUDENT_ID;

    @MockitoBean
    protected BankHoldQueryClient bankHoldQueryClient;

    @MockitoSpyBean
    protected ChestDrawer drawer;

    @Autowired
    private HoldRequestTimeoutService holdRequestTimeoutService;

    @Autowired
    private BankHoldReconciliationService bankHoldReconciliationService;

    @Autowired
    protected ConfirmationDeadlineService confirmationDeadlineService;

    @Autowired
    protected Clock clock;

    @Autowired
    protected AccountingHoldEventHandler holdEventHandler;

    @Autowired
    private AccountingItemCreditedEventHandler itemCreditedHandler;

    // ------------------------------------------------------------------ replay of the purchase

    @Test
    @DisplayName("BDD 2: la misma clave después de cambiar, despublicar y borrar el cofre devuelve la orden guardada")
    void replay_afterTheChestChanged_should_returnTheStoredOrder() {
        String course = course("sp-rp-chg");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        ResponseEntity<String> first = purchase(course, chestId, "k-sp-chg", STUDENT);
        long orderId = read(first).path("order_id").asLong();
        awaitStatus(orderId, OrderStatus.CONFIRMED);
        ChestOrderDrawEntity before = drawOf(orderId);
        clearInvocations(drawer);

        changeTheChest(chestId, ChestStatus.DEACTIVATED);
        ResponseEntity<String> unpublished = purchase(course, chestId, "k-sp-chg", STUDENT);
        deleteTheChest(chestId);
        ResponseEntity<String> deleted = purchase(course, chestId, "k-sp-chg", STUDENT);

        for (ResponseEntity<String> replay : List.of(unpublished, deleted)) {
            assertThat(replay.getStatusCode().value()).as("replay (body %s)", replay.getBody()).isEqualTo(202);
            JsonNode body = read(replay);
            assertThat(body.path("order_id").asLong()).isEqualTo(orderId);
            assertThat(body.path("order_kind").asText()).isEqualTo("CHEST");
            assertThat(body.path("chest_id").asLong()).isEqualTo(chestId);
            assertThat(body.path("status").asText()).isEqualTo("CONFIRMED");
        }
        assertThat(orderRepository.findById(orderId).orElseThrow().getAppliedPrice()).isEqualByComparingTo("100.00");
        assertThat(events(orderId, "HOLD_CREATE_REQUESTED")).hasSize(1);
        assertDrawUnchanged(orderId, before);
    }

    @Test
    @DisplayName("BDD 2: la misma clave con el límite de 1 por día ya usado devuelve la orden, no 422")
    void replay_withTheLimitUsed_should_returnTheStoredOrder() {
        String course = course("sp-rp-lim");
        long chestId = publishedChest(course, "{\"max_per_student\": 1, \"period\": \"DAY\"}",
                rarePrize(shield(course, 10), "EPIC"));
        long orderId = buy(course, chestId, "k-sp-lim", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);
        ChestOrderDrawEntity before = drawOf(orderId);
        clearInvocations(drawer);

        ResponseEntity<String> replay = purchase(course, chestId, "k-sp-lim", STUDENT);

        assertThat(replay.getStatusCode().value()).as("replay (body %s)", replay.getBody()).isEqualTo(202);
        assertThat(read(replay).path("order_id").asLong()).isEqualTo(orderId);
        assertThat(events(orderId, "HOLD_CREATE_REQUESTED")).hasSize(1);
        assertDrawUnchanged(orderId, before);
    }

    @Test
    @DisplayName("BDD 2: la misma clave sobre una orden rechazada, cancelada o confirmada devuelve esa orden sin otro hold")
    void replay_ofAnEndedOrder_should_returnItWithNoNewHold() {
        String course = course("sp-rp-end");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        long rejected = buy(course, chestId, "k-sp-rej", MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID);
        long cancelled = buy(course, chestId, "k-sp-can", MockOrderEventPublisher.ITEM_CREDIT_FAILED_STUDENT_ID);
        long confirmed = buy(course, chestId, "k-sp-con", STUDENT);
        awaitStatus(rejected, OrderStatus.REJECTED_INSUFFICIENT_FUNDS);
        awaitStatus(cancelled, OrderStatus.CANCELLED);
        awaitStatus(confirmed, OrderStatus.CONFIRMED);
        ChestOrderDrawEntity rejectedDraw = drawOf(rejected);
        ChestOrderDrawEntity cancelledDraw = drawOf(cancelled);
        ChestOrderDrawEntity confirmedDraw = drawOf(confirmed);
        clearInvocations(drawer);

        assertReplay(course, chestId, "k-sp-rej", MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID, rejected,
                "REJECTED_INSUFFICIENT_FUNDS");
        assertReplay(course, chestId, "k-sp-can", MockOrderEventPublisher.ITEM_CREDIT_FAILED_STUDENT_ID, cancelled,
                "CANCELLED");
        assertReplay(course, chestId, "k-sp-con", STUDENT, confirmed, "CONFIRMED");

        assertDrawUnchanged(rejected, rejectedDraw);
        assertDrawUnchanged(cancelled, cancelledDraw);
        assertDrawUnchanged(confirmed, confirmedDraw);
    }

    // ------------------------------------------------------------------ timeout and reconciliation jobs

    @Test
    @DisplayName("Timeout del pedido de hold: la orden de cofre queda EXPIRED con el mismo sorteo")
    void holdRequestTimeout_should_expireTheOrderAndKeepTheDraw() {
        String course = course("sp-hr-tmo");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        long orderId = placeOrder(course, chestId, STUDENT, "k-sp-hrt");
        ChestOrderDrawEntity before = drawOf(orderId);
        clearInvocations(drawer);
        rewind(orderId, OrderStatus.HOLD_REQUESTED, null, null, localNow().minusMinutes(10));
        changeTheChest(chestId, ChestStatus.DEACTIVATED);

        tickUntil(holdRequestTimeoutService::expireTimedOutHoldRequests, orderId, OrderStatus.EXPIRED);

        assertDrawUnchanged(orderId, before);
    }

    @Test
    @DisplayName("Conciliación del hold vencido: con Banco RELEASED la orden queda EXPIRED con el mismo sorteo")
    void lapsedHoldReleased_should_expireTheOrderAndKeepTheDraw() {
        String course = course("sp-gh-rel");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        long orderId = placeOrder(course, chestId, STUDENT, "k-sp-ghr");
        ChestOrderDrawEntity before = drawOf(orderId);
        clearInvocations(drawer);
        rewind(orderId, OrderStatus.HOLD_GRANTED, "hld-sp-" + orderId, utcNow().minusMinutes(10),
                localNow().minusMinutes(10));
        stubBank(orderId, BankHoldStatus.RELEASED);
        changeTheChest(chestId, ChestStatus.DEACTIVATED);

        tickUntil(bankHoldReconciliationService::reconcileLapsedGrantedHolds, orderId, OrderStatus.EXPIRED);

        assertDrawUnchanged(orderId, before);
    }

    @Test
    @DisplayName("Conciliación del hold vencido: con Banco PENDING la orden sigue HOLD_GRANTED con el mismo sorteo")
    void lapsedHoldPending_should_leaveTheOrder() {
        String course = course("sp-gh-pen");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        long orderId = placeOrder(course, chestId, STUDENT, "k-sp-ghp");
        ChestOrderDrawEntity before = drawOf(orderId);
        clearInvocations(drawer);
        String holdId = "hld-sp-" + orderId;
        rewind(orderId, OrderStatus.HOLD_GRANTED, holdId, utcNow().minusMinutes(10), localNow().minusMinutes(10));
        stubBank(orderId, BankHoldStatus.PENDING);

        for (int tick = 0; tick < MAX_TICKS; tick++) {
            bankHoldReconciliationService.reconcileLapsedGrantedHolds();
        }

        verify(bankHoldQueryClient, atLeastOnce()).getHoldStatus(eq(holdId), any());
        assertThat(statusOf(orderId)).isEqualTo(OrderStatus.HOLD_GRANTED);
        assertDrawUnchanged(orderId, before);
    }

    @Test
    @DisplayName("Deadline con el ítem en camino: se cancela, se revoca y se libera el hold, con el mismo sorteo")
    void deadlineWithTheItemOnItsWay_should_rollBackAndKeepTheDraw() {
        String course = course("sp-dl-req");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        long orderId = buy(course, chestId, "k-sp-dlq", WAITING_ITEM);
        awaitStatus(orderId, OrderStatus.ITEM_PROVISION_REQUESTED);
        ChestOrderDrawEntity before = drawOf(orderId);
        clearInvocations(drawer);
        overdue(orderId, OrderStatus.ITEM_PROVISION_REQUESTED);
        changeTheChest(chestId, ChestStatus.DEACTIVATED);

        tickUntil(confirmationDeadlineService::rollBackOverdueOrders, orderId, OrderStatus.CANCELLED);

        assertThat(orderRepository.findById(orderId).orElseThrow().getCancellationReason())
                .isEqualTo(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        assertThat(events(orderId, "ITEM_REVOKE_REQUESTED")).hasSize(1);
        assertThat(events(orderId, "HOLD_RELEASE_REQUESTED")).hasSize(1);
        assertDrawUnchanged(orderId, before);
    }

    @Test
    @DisplayName("Deadline con el equipamiento entregado y el hold COMMITTED: CONFIRMED sin evento de ítem, mismo sorteo")
    void deadlineCommittedEquipment_should_confirmFromTheDraw() {
        String course = course("sp-dl-ceq");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        long orderId = provisionedOrder(course, chestId, "k-sp-dce");
        ChestOrderDrawEntity before = drawOf(orderId);
        clearInvocations(drawer);
        stubBank(orderId, BankHoldStatus.COMMITTED);
        changeTheChest(chestId, ChestStatus.DEACTIVATED);

        tickUntil(confirmationDeadlineService::rollBackOverdueOrders, orderId, OrderStatus.CONFIRMED);

        assertThat(events(orderId, "ITEM_CONFIRMED")).hasSize(1);
        assertThat(events(orderId, "LIFE_PURCHASE_CONFIRMED")).isEmpty();
        assertThat(events(orderId, "PURCHASE_CONFIRMED")).hasSize(1);
        assertDrawUnchanged(orderId, before);
    }

    @Test
    @DisplayName("Deadline con la vida entregada y el hold COMMITTED: CONFIRMED con las vidas de la copia, mismo sorteo")
    void deadlineCommittedLife_should_confirmWithTheLivesOfTheCopy() {
        String course = course("sp-dl-clf");
        long chestId = publishedChest(course, rarePrize(lifeOffer(course, 2), "COMMON"));
        long orderId = provisionedOrder(course, chestId, "k-sp-dcl");
        ChestOrderDrawEntity before = drawOf(orderId);
        clearInvocations(drawer);
        stubBank(orderId, BankHoldStatus.COMMITTED);
        changeTheChest(chestId, ChestStatus.DEACTIVATED);

        tickUntil(confirmationDeadlineService::rollBackOverdueOrders, orderId, OrderStatus.CONFIRMED);

        assertThat(events(orderId, "LIFE_PURCHASE_CONFIRMED")).singleElement()
                .satisfies(event -> assertThat(payload(event).path("quantity").asInt()).isEqualTo(2));
        assertDrawUnchanged(orderId, before);
    }

    @Test
    @DisplayName("Deadline con el equipamiento entregado y el hold RELEASED: se cancela y se revoca, mismo sorteo")
    void deadlineReleasedEquipment_should_rollBack() {
        String course = course("sp-dl-req2");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        long orderId = provisionedOrder(course, chestId, "k-sp-dre");
        ChestOrderDrawEntity before = drawOf(orderId);
        clearInvocations(drawer);
        stubBank(orderId, BankHoldStatus.RELEASED);

        tickUntil(confirmationDeadlineService::rollBackOverdueOrders, orderId, OrderStatus.CANCELLED);

        assertThat(orderRepository.findById(orderId).orElseThrow().getCancellationReason())
                .isEqualTo(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        assertThat(events(orderId, "ITEM_REVOKE_REQUESTED")).hasSize(1);
        assertDrawUnchanged(orderId, before);
    }

    @Test
    @DisplayName("Deadline con la vida entregada y el hold RELEASED: HOLD_NOT_SETTLED, como la vida directa, mismo sorteo")
    void deadlineReleasedLife_should_beNotSettled() {
        String course = course("sp-dl-rlf");
        long chestId = publishedChest(course, rarePrize(lifeOffer(course, 1), "COMMON"));
        long orderId = provisionedOrder(course, chestId, "k-sp-drl");
        ChestOrderDrawEntity before = drawOf(orderId);
        clearInvocations(drawer);
        stubBank(orderId, BankHoldStatus.RELEASED);

        tickUntil(confirmationDeadlineService::rollBackOverdueOrders, orderId, OrderStatus.CANCELLED);

        assertThat(orderRepository.findById(orderId).orElseThrow().getCancellationReason())
                .isEqualTo(OrderCancellationReason.HOLD_NOT_SETTLED);
        assertThat(events(orderId, "LIFE_PURCHASE_CONFIRMED")).isEmpty();
        assertDrawUnchanged(orderId, before);
    }

    // ------------------------------------------------------------------ repeated and late events

    @Test
    @DisplayName("HOLD_CONFIRMED repetido de una vida, con el mismo event id y con otro: un solo LIFE_PURCHASE_CONFIRMED")
    void duplicateHoldConfirmedOfALife_should_publishOneLifeEvent() {
        String course = course("sp-ev-hcl");
        long chestId = publishedChest(course, rarePrize(lifeOffer(course, 2), "COMMON"));
        long orderId = buy(course, chestId, "k-sp-ehc", STUDENT);
        awaitStatus(orderId, OrderStatus.CONFIRMED);
        ChestOrderDrawEntity before = drawOf(orderId);
        clearInvocations(drawer);
        EventEnvelope<HoldEventDto> again = holdConfirmed(orderId, UUID.randomUUID());

        holdEventHandler.handle(again);
        holdEventHandler.handle(again);
        holdEventHandler.handle(holdConfirmed(orderId, UUID.randomUUID()));

        assertThat(statusOf(orderId)).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(events(orderId, "LIFE_PURCHASE_CONFIRMED")).hasSize(1);
        assertThat(events(orderId, "PURCHASE_CONFIRMED")).hasSize(1);
        assertDrawUnchanged(orderId, before);
    }

    @Test
    @DisplayName("ITEM_CREDITED repetido con la orden en camino: una sola confirmación del hold")
    void duplicateItemCredited_should_requestOneConfirmation() {
        String course = course("sp-ev-icr");
        long chestId = publishedChest(course, rarePrize(shield(course, 10), "EPIC"));
        long orderId = buy(course, chestId, "k-sp-eic", WAITING_ITEM);
        awaitStatus(orderId, OrderStatus.ITEM_PROVISION_REQUESTED);
        ChestOrderDrawEntity before = drawOf(orderId);
        clearInvocations(drawer);
        OrderEntity order = orderRepository.findById(orderId).orElseThrow();
        EventEnvelope<ItemCreditedPayloadDto> credited = new EventEnvelope<>(UUID.randomUUID(),
                AccountingItemCreditedEventHandler.EVENT_TYPE_ITEM_CREDITED, 1, Instant.now(), ACCOUNTING,
                new ItemCreditedPayloadDto(order.getStudentId(), order.getCourseId(), "item-sp-" + orderId,
                        before.getRewardName(), ItemType.SHIELD, order.bankOrderId()))
                .withOrganization(TestOrganizations.ORG_A);

        itemCreditedHandler.handle(credited);
        itemCreditedHandler.handle(credited);
        awaitStatus(orderId, OrderStatus.CONFIRMED);

        assertThat(events(orderId, "HOLD_CONFIRM_REQUESTED")).hasSize(1);
        assertThat(events(orderId, "PURCHASE_CONFIRMED")).hasSize(1);
        assertDrawUnchanged(orderId, before);
    }

    @Test
    @DisplayName("Banco rechaza la confirmación y la conciliación encuentra el hold COMMITTED: CONFIRMED desde la copia")
    void rejectedConfirmation_should_reconcileFromTheDraw() {
        String course = course("sp-ev-rej");
        long chestId = publishedChest(course, rarePrize(lifeOffer(course, 3), "COMMON"));
        when(bankHoldQueryClient.getHoldStatus(anyString(), any())).thenAnswer(call -> {
            String holdId = call.getArgument(0);
            OrderEntity order = orderRepository.findByHoldId(holdId).orElseThrow();
            return new BankHoldStatusResponseDto(holdId, order.bankOrderId(), HOLD_ORDER_TYPE,
                    order.getAppliedPrice(), BankHoldStatus.COMMITTED, Instant.now().plusSeconds(300), null);
        });

        long orderId = buy(course, chestId, "k-sp-erj", MockBankHoldClient.CONFIRM_FAILED_STUDENT_ID);
        awaitStatus(orderId, OrderStatus.CONFIRMED);

        assertThat(events(orderId, "LIFE_PURCHASE_CONFIRMED")).singleElement()
                .satisfies(event -> assertThat(payload(event).path("quantity").asInt()).isEqualTo(3));
        verify(drawer, times(1)).draw(any(), any());
        assertThat(drawRepository.findAll().stream().filter(draw -> draw.getOrderId().equals(orderId))).hasSize(1);
    }

    // ------------------------------------------------------------------ helpers

    /** {@code HOLD_CONFIRMED} for the confirmation the order requested, as Banco sends it. */
    protected EventEnvelope<HoldEventDto> holdConfirmed(long orderId, UUID eventId) {
        OutboxEventEntity confirm = events(orderId, "HOLD_CONFIRM_REQUESTED").get(0);
        OrderEntity order = orderRepository.findById(orderId).orElseThrow();
        return new EventEnvelope<>(eventId, "HOLD_CONFIRMED", 1, Instant.now(), ACCOUNTING,
                new HoldEventDto(confirm.getId().toString(), order.getHoldId(), null, null, null,
                        order.getAppliedPrice())).withOrganization(TestOrganizations.ORG_A);
    }

    /**
     * Buys a chest with a student whose hold confirmation Banco never answers, so the order waits
     * at {@code ITEM_PROVISIONED}, and makes it overdue for the confirmation deadline.
     */
    protected long provisionedOrder(String course, long chestId, String key) {
        long orderId = buy(course, chestId, key, CONFIRM_PENDING);
        awaitStatus(orderId, OrderStatus.ITEM_PROVISIONED);
        overdue(orderId, OrderStatus.ITEM_PROVISIONED);
        return orderId;
    }

    /** Moves the hold expiry and the last update of an order ten minutes back. */
    protected void overdue(long orderId, OrderStatus status) {
        rewind(orderId, status, null, utcNow().minusMinutes(10), localNow().minusMinutes(10));
    }

    protected Long lifeOffer(String course, int lives) {
        return saveOffer(CourseCatalogOfferEntity.builder().courseId(course)
                .templateId("TPL_CHEST_" + UUID.randomUUID()).itemType(ItemType.LIFE).customName("Vidas")
                .coinPrice(30).livesGranted(lives).active(true).deleted(false).build());
    }

    /** Banco answers the hold of the order with this status, for its own hold and order ids. */
    protected void stubBank(long orderId, BankHoldStatus status) {
        OrderEntity order = orderRepository.findById(orderId).orElseThrow();
        when(bankHoldQueryClient.getHoldStatus(eq(order.getHoldId()), any())).thenReturn(new BankHoldStatusResponseDto(
                order.getHoldId(), order.bankOrderId(), HOLD_ORDER_TYPE,
                order.getAppliedPrice(), status, Instant.now().plusSeconds(300),
                status == BankHoldStatus.RELEASED ? "TTL_EXPIRED" : null));
    }

    /**
     * The professor edits every prize copy and leaves the chest at another status and price: a
     * path that read the live chest would now see something else.
     */
    protected void changeTheChest(long chestId, ChestStatus status) {
        for (ChestRewardEntity prize : prizesOf(chestId)) {
            prize.setItemSnapshot(prize.getItemSnapshot().toBuilder().charges(9).itemName("Premio editado").build());
            rewardRepository.saveAndFlush(prize);
        }
        ChestEntity chest = chestRepository.findById(chestId).orElseThrow();
        chest.setCoinPrice(999);
        chest.setStatus(status);
        chestRepository.saveAndFlush(chest);
    }

    protected void deleteTheChest(long chestId) {
        ChestEntity chest = chestRepository.findById(chestId).orElseThrow();
        chest.setDeleted(true);
        chestRepository.saveAndFlush(chest);
    }

    /** Runs a job until the order reaches the status, or fails after {@link #MAX_TICKS} ticks. */
    protected void tickUntil(Runnable job, long orderId, OrderStatus expected) {
        for (int tick = 0; tick < MAX_TICKS && statusOf(orderId) != expected; tick++) {
            job.run();
        }
        assertThat(statusOf(orderId)).as("status of order %s", orderId).isEqualTo(expected);
    }

    protected OrderStatus statusOf(long orderId) {
        return orderRepository.findById(orderId).orElseThrow().getStatus();
    }

    protected ChestOrderDrawEntity drawOf(long orderId) {
        return drawRepository.findByOrganizationIdAndOrderId(TestOrganizations.ORG_A, orderId).orElseThrow();
    }

    /** The draw of the order is the same row as before, it is the only one, and nothing drew. */
    protected void assertDrawUnchanged(long orderId, ChestOrderDrawEntity before) {
        assertThat(drawRepository.findAll().stream().filter(draw -> draw.getOrderId().equals(orderId)))
                .as("draws of order %s", orderId).hasSize(1);
        assertThat(drawOf(orderId)).usingRecursiveComparison().isEqualTo(before);
        verify(drawer, never()).draw(any(), any());
    }

    private void assertReplay(String course, long chestId, String key, String student, long orderId,
                              String status) {
        ResponseEntity<String> replay = purchase(course, chestId, key, student);
        assertThat(replay.getStatusCode().value()).as("replay %s (body %s)", key, replay.getBody()).isEqualTo(202);
        assertThat(read(replay).path("order_id").asLong()).isEqualTo(orderId);
        assertThat(read(replay).path("status").asText()).isEqualTo(status);
        assertThat(events(orderId, "HOLD_CREATE_REQUESTED")).hasSize(1);
    }

    protected LocalDateTime localNow() {
        return LocalDateTime.now(clock);
    }

    protected static LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
