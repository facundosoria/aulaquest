package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Counts of chest purchases per student, with and without a period start
 * (US-12004 T03 / Task #12018). The queries never compare a parameter with
 * {@code IS NULL}, so they also run on PostgreSQL (issue 303); the subclass
 * {@code ChestPurchaseCountPostgresTest} runs the same cases there.
 */
@DataJpaTest
@DisplayName("Chest purchase counts with and without a period start")
public class ChestPurchaseCountRepositoryTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "STUDENT_101";
    private static final LocalDateTime SINCE = LocalDateTime.of(2026, 10, 19, 3, 0);
    private static final Set<OrderStatus> QUOTA = EnumSet.of(OrderStatus.CONFIRMED, OrderStatus.CREATED,
            OrderStatus.HOLD_REQUESTED, OrderStatus.HOLD_GRANTED, OrderStatus.ITEM_PROVISION_REQUESTED,
            OrderStatus.ITEM_PROVISIONED);

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private ChestRepository chestRepository;

    private ChestEntity chest;

    @BeforeEach
    void createChest() {
        chest = chest("Cofre del conteo");
    }

    @Test
    void ever_should_countConfirmedAndInFlight_only() {
        for (OrderStatus status : OrderStatus.values()) {
            save(chest.getId(), STUDENT_ID, status, SINCE.plusHours(1), false);
        }

        assertThat(counts(orderRepository.countChestPurchasesEver(TestOrganizations.ORG_A, List.of(chest.getId()), STUDENT_ID, QUOTA)))
                .containsExactly(Map.entry(chest.getId(), 6L));
    }

    @Test
    void otherStudentOtherChestAndDeleted_should_notCount() {
        ChestEntity other = chest("Otro cofre");
        save(chest.getId(), "STUDENT_OTHER", OrderStatus.CONFIRMED, SINCE.plusHours(1), false);
        save(other.getId(), STUDENT_ID, OrderStatus.CONFIRMED, SINCE.plusHours(1), false);
        save(chest.getId(), STUDENT_ID, OrderStatus.CONFIRMED, SINCE.plusHours(1), true);

        assertThat(orderRepository.countChestPurchasesEver(TestOrganizations.ORG_A, List.of(chest.getId()), STUDENT_ID, QUOTA)).isEmpty();
        assertThat(orderRepository.countChestPurchasesSince(TestOrganizations.ORG_A, List.of(chest.getId()), STUDENT_ID, QUOTA, SINCE))
                .isEmpty();
    }

    @Test
    void since_should_includeTheStart_and_excludeTheMicrosecondBefore() {
        save(chest.getId(), STUDENT_ID, OrderStatus.CONFIRMED, SINCE, false);
        save(chest.getId(), STUDENT_ID, OrderStatus.CONFIRMED, SINCE.minusNanos(1_000), false);

        assertThat(counts(orderRepository.countChestPurchasesSince(TestOrganizations.ORG_A, List.of(chest.getId()), STUDENT_ID, QUOTA,
                SINCE))).containsExactly(Map.entry(chest.getId(), 1L));
        assertThat(counts(orderRepository.countChestPurchasesEver(TestOrganizations.ORG_A, List.of(chest.getId()), STUDENT_ID, QUOTA)))
                .containsExactly(Map.entry(chest.getId(), 2L));
    }

    @Test
    void severalChests_should_beGroupedByChest_withAndWithoutStart() {
        ChestEntity second = chest("Segundo cofre");
        ChestEntity empty = chest("Cofre sin compras");
        save(chest.getId(), STUDENT_ID, OrderStatus.CREATED, SINCE.plusMinutes(10), false);
        save(chest.getId(), STUDENT_ID, OrderStatus.CONFIRMED, SINCE.plusMinutes(20), false);
        save(second.getId(), STUDENT_ID, OrderStatus.HOLD_GRANTED, SINCE.plusMinutes(30), false);
        save(second.getId(), STUDENT_ID, OrderStatus.CANCELLED, SINCE.plusMinutes(40), false);
        List<Long> ids = List.of(chest.getId(), second.getId(), empty.getId());

        Map<Long, Long> expected = Map.of(chest.getId(), 2L, second.getId(), 1L);
        assertThat(counts(orderRepository.countChestPurchasesSince(TestOrganizations.ORG_A, ids, STUDENT_ID, QUOTA, SINCE)))
                .isEqualTo(expected);
        assertThat(counts(orderRepository.countChestPurchasesEver(TestOrganizations.ORG_A, ids, STUDENT_ID, QUOTA))).isEqualTo(expected);
    }

    private static Map<Long, Long> counts(List<ChestPurchaseCountView> rows) {
        return rows.stream().collect(Collectors.toMap(ChestPurchaseCountView::getChestId,
                ChestPurchaseCountView::getPurchases));
    }

    private ChestEntity chest(String name) {
        return chestRepository.saveAndFlush(ChestEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .createdBy("prof-1")
                .name(name)
                .coinPrice(100)
                .build());
    }

    private void save(Long chestId, String studentId, OrderStatus status, LocalDateTime createdAt, boolean deleted) {
        orderRepository.saveAndFlush(OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(studentId)
                .orderKind(OrderKind.CHEST)
                .chestId(chestId)
                .appliedPrice(new BigDecimal("100.00"))
                .status(status)
                .idempotencyKey(UUID.randomUUID().toString())
                .createdAt(createdAt)
                .updatedAt(createdAt)
                .deleted(deleted)
                .build());
    }
}
