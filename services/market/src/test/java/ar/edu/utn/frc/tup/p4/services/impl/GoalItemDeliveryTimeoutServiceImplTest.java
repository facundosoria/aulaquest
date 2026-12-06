package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link GoalItemDeliveryTimeoutServiceImpl} (US-9474 T04).
 */
@ExtendWith(MockitoExtension.class)
class GoalItemDeliveryTimeoutServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-10-17T15:00:00Z");
    private static final LocalDateTime NOW_LOCAL = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);
    private static final LocalDateTime CUTOFF = NOW_LOCAL.minusHours(1);

    @Mock
    private GoalContributionRepository goalContributionRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    private SimpleMeterRegistry registry;

    private GoalItemDeliveryTimeoutServiceImpl service;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        registry = new SimpleMeterRegistry();
        GoalProperties properties = new GoalProperties();
        properties.setItemCreditTimeout(Duration.ofHours(1));
        properties.setItemCreditCheckBatchSize(2);
        service = new GoalItemDeliveryTimeoutServiceImpl(goalContributionRepository, properties,
                new GoalItemDeliveryMetrics(registry), new TransactionTemplate(transactionManager),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("an overdue requested delivery is failed, saved and counted once as a timeout")
    void failOverdueDeliveries_shouldFailAnOverdueDelivery() {
        GoalContributionEntity overdue = contribution(1L, GoalItemDeliveryStatus.ITEM_REQUESTED,
                CUTOFF.minusMinutes(1));
        page(overdue);
        when(goalContributionRepository.findById(1L)).thenReturn(Optional.of(overdue));

        service.failOverdueDeliveries();

        assertThat(overdue.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.ITEM_FAILED);
        verify(goalContributionRepository).saveAndFlush(overdue);
        assertThat(timeouts()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("a delivery credited, or no longer overdue, when re-read is left unchanged")
    void failOverdueDeliveries_shouldSkip_whenTheReReadDeliveryChanged() {
        GoalContributionEntity paged = contribution(1L, GoalItemDeliveryStatus.ITEM_REQUESTED, CUTOFF.minusMinutes(1));
        GoalContributionEntity credited = contribution(1L, GoalItemDeliveryStatus.ITEM_CREDITED,
                CUTOFF.minusMinutes(1));
        GoalContributionEntity pagedToo = contribution(2L, GoalItemDeliveryStatus.ITEM_REQUESTED,
                CUTOFF.minusMinutes(1));
        GoalContributionEntity notOverdue = contribution(2L, GoalItemDeliveryStatus.ITEM_REQUESTED, CUTOFF);
        page(paged, pagedToo);
        when(goalContributionRepository.findById(1L)).thenReturn(Optional.of(credited));
        when(goalContributionRepository.findById(2L)).thenReturn(Optional.of(notOverdue));

        service.failOverdueDeliveries();

        assertThat(credited.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.ITEM_CREDITED);
        assertThat(notOverdue.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.ITEM_REQUESTED);
        verify(goalContributionRepository, never()).saveAndFlush(any());
        assertThat(timeouts()).isZero();
    }

    @Test
    @DisplayName("a concurrent writer winning one delivery skips it, uncounted, and the batch goes on")
    void failOverdueDeliveries_shouldSkipAConcurrentConflict_andContinue() {
        GoalContributionEntity lost = contribution(1L, GoalItemDeliveryStatus.ITEM_REQUESTED, CUTOFF.minusMinutes(5));
        GoalContributionEntity won = contribution(2L, GoalItemDeliveryStatus.ITEM_REQUESTED, CUTOFF.minusMinutes(5));
        page(lost, won);
        when(goalContributionRepository.findById(1L)).thenReturn(Optional.of(lost));
        when(goalContributionRepository.findById(2L)).thenReturn(Optional.of(won));
        when(goalContributionRepository.saveAndFlush(lost))
                .thenThrow(new ObjectOptimisticLockingFailureException(GoalContributionEntity.class, 1L));

        service.failOverdueDeliveries();

        assertThat(won.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.ITEM_FAILED);
        assertThat(timeouts()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("the page is read with ITEM_REQUESTED, now - timeout and the configured batch")
    void failOverdueDeliveries_shouldQueryWithTheCutoffAndBatch() {
        page();

        service.failOverdueDeliveries();

        verify(goalContributionRepository).findByItemStatusAndItemRequestedAtBefore(
                GoalItemDeliveryStatus.ITEM_REQUESTED, CUTOFF, Limit.of(2));
    }

    private void page(GoalContributionEntity... contributions) {
        when(goalContributionRepository.findByItemStatusAndItemRequestedAtBefore(
                GoalItemDeliveryStatus.ITEM_REQUESTED, CUTOFF, Limit.of(2))).thenReturn(List.of(contributions));
    }

    private static GoalContributionEntity contribution(Long id, GoalItemDeliveryStatus status,
            LocalDateTime requestedAt) {
        return GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .goalId(3L)
                .studentId("usr-student-" + id)
                .itemStatus(status)
                .itemRequestedAt(requestedAt)
                .build();
    }

    private double timeouts() {
        return registry.get(GoalItemDeliveryMetrics.ITEM_DELIVERY_FAILED_METRIC)
                .tag(GoalItemDeliveryMetrics.CAUSE_TAG, GoalItemDeliveryMetrics.CAUSE_TIMEOUT)
                .counter().count();
    }
}
