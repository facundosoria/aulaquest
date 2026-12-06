package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChestPurchaseCountView;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("OrderChestPurchaseCounter: real chest purchase count (US-12004 T03)")
class OrderChestPurchaseCounterTest {

    private static final LocalDateTime MONDAY = LocalDateTime.parse("2026-10-19T03:00");
    private static final String STUDENT = "student-a";

    @Mock
    private OrderRepository orderRepository;

    @InjectMocks
    private OrderChestPurchaseCounter counter;

    @Test
    void quotaStatuses_should_beConfirmedAndTheFiveInFlight() {
        assertThat(OrderChestPurchaseCounter.QUOTA_STATUSES).containsExactlyInAnyOrderElementsOf(EnumSet.of(
                OrderStatus.CONFIRMED, OrderStatus.CREATED, OrderStatus.HOLD_REQUESTED, OrderStatus.HOLD_GRANTED,
                OrderStatus.ITEM_PROVISION_REQUESTED, OrderStatus.ITEM_PROVISIONED));
    }

    @Test
    void periodStart_should_countSinceThatStart() {
        when(orderRepository.countChestPurchasesSince(TestOrganizations.ORG_A, List.of(1L, 2L), STUDENT,
                OrderChestPurchaseCounter.QUOTA_STATUSES, MONDAY)).thenReturn(List.of(row(1L, 2L), row(2L, 1L)));

        assertThat(counter.countPurchases(TestOrganizations.ORG_A, List.of(1L, 2L), STUDENT, MONDAY)).containsOnly(
                java.util.Map.entry(1L, 2L), java.util.Map.entry(2L, 1L));
        verify(orderRepository, never()).countChestPurchasesEver(any(), anyCollection(), anyString(), anyCollection());
    }

    @Test
    void nullPeriodStart_should_countEverything() {
        when(orderRepository.countChestPurchasesEver(TestOrganizations.ORG_A, List.of(1L), STUDENT, OrderChestPurchaseCounter.QUOTA_STATUSES))
                .thenReturn(List.of(row(1L, 3L)));

        assertThat(counter.countPurchases(TestOrganizations.ORG_A, List.of(1L), STUDENT, null)).containsOnly(java.util.Map.entry(1L, 3L));
        verify(orderRepository, never()).countChestPurchasesSince(any(), anyCollection(), anyString(), anyCollection(),
                any());
    }

    @Test
    void noChests_should_answerEmpty_withoutQuerying() {
        assertThat(counter.countPurchases(TestOrganizations.ORG_A, List.of(), STUDENT, MONDAY)).isEmpty();
        assertThat(counter.countPurchases(TestOrganizations.ORG_A, List.of(), STUDENT, null)).isEmpty();
        verifyNoInteractions(orderRepository);
    }

    @Test
    void oneChestWithoutRow_should_countZero() {
        when(orderRepository.countChestPurchasesSince(TestOrganizations.ORG_A, List.of(9L), STUDENT, OrderChestPurchaseCounter.QUOTA_STATUSES,
                MONDAY)).thenReturn(List.of());

        assertThat(counter.countPurchases(TestOrganizations.ORG_A, 9L, STUDENT, MONDAY)).isZero();
    }

    private static ChestPurchaseCountView row(Long chestId, Long purchases) {
        return new ChestPurchaseCountView() {
            @Override
            public Long getChestId() {
                return chestId;
            }

            @Override
            public Long getPurchases() {
                return purchases;
            }
        };
    }
}
