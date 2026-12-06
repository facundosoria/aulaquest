package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link GoalItemDeliveryTracker} (US-9474 T04).
 */
@ExtendWith(MockitoExtension.class)
class GoalItemDeliveryTrackerTest {

    private static final Long CONTRIBUTION_ID = 7L;
    private static final String ITEM_INSTANCE_ID = "item-inst-9538";
    private static final String REASON = "INVENTORY_CAPACITY_EXCEEDED";

    @Mock
    private GoalContributionRepository goalContributionRepository;

    private SimpleMeterRegistry registry;

    private GoalItemDeliveryTracker tracker;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        tracker = new GoalItemDeliveryTracker(goalContributionRepository, new GoalItemDeliveryMetrics(registry));
    }

    @Test
    @DisplayName("ITEM_CREDITED moves a requested delivery to ITEM_CREDITED; a second one changes nothing")
    void applyItemCredited_shouldCreditARequestedDelivery_once() {
        GoalContributionEntity contribution = stored(GoalItemDeliveryStatus.ITEM_REQUESTED);

        tracker.applyItemCredited(CONTRIBUTION_ID, ITEM_INSTANCE_ID);
        tracker.applyItemCredited(CONTRIBUTION_ID, ITEM_INSTANCE_ID);

        assertThat(contribution.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.ITEM_CREDITED);
        assertThat(failures()).isZero();
    }

    @Test
    @DisplayName("a late ITEM_CREDITED corrects a failed delivery to ITEM_CREDITED")
    void applyItemCredited_shouldCorrectAFailedDelivery() {
        GoalContributionEntity contribution = stored(GoalItemDeliveryStatus.ITEM_FAILED);

        tracker.applyItemCredited(CONTRIBUTION_ID, ITEM_INSTANCE_ID);

        assertThat(contribution.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.ITEM_CREDITED);
    }

    @ParameterizedTest(name = "ITEM_CREDITED on {0} is ignored")
    @EnumSource(value = GoalItemDeliveryStatus.class, names = {"PENDING", "NOT_APPLICABLE"})
    @DisplayName("ITEM_CREDITED on a delivery never requested is ignored without throwing")
    void applyItemCredited_shouldIgnore_whenNeverRequested(GoalItemDeliveryStatus status) {
        GoalContributionEntity contribution = stored(status);

        tracker.applyItemCredited(CONTRIBUTION_ID, ITEM_INSTANCE_ID);

        assertThat(contribution.getItemStatus()).isEqualTo(status);
    }

    @Test
    @DisplayName("ITEM_CREDIT_FAILED fails a requested delivery and counts it once; a repeat changes nothing")
    void applyItemCreditFailed_shouldFailARequestedDelivery_once() {
        GoalContributionEntity contribution = stored(GoalItemDeliveryStatus.ITEM_REQUESTED);

        tracker.applyItemCreditFailed(CONTRIBUTION_ID, REASON);
        tracker.applyItemCreditFailed(CONTRIBUTION_ID, REASON);

        assertThat(contribution.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.ITEM_FAILED);
        assertThat(failures()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("ITEM_CREDIT_FAILED on a credited delivery is ignored")
    void applyItemCreditFailed_shouldIgnore_whenAlreadyCredited() {
        GoalContributionEntity contribution = stored(GoalItemDeliveryStatus.ITEM_CREDITED);

        tracker.applyItemCreditFailed(CONTRIBUTION_ID, REASON);

        assertThat(contribution.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.ITEM_CREDITED);
        assertThat(failures()).isZero();
    }

    @Test
    @DisplayName("a missing contribution is logged and ignored")
    void apply_shouldIgnore_whenContributionIsMissing() {
        when(goalContributionRepository.findById(CONTRIBUTION_ID)).thenReturn(Optional.empty());

        assertThatNoException().isThrownBy(() -> {
            tracker.applyItemCredited(CONTRIBUTION_ID, ITEM_INSTANCE_ID);
            tracker.applyItemCreditFailed(CONTRIBUTION_ID, REASON);
        });
        assertThat(failures()).isZero();
    }

    private GoalContributionEntity stored(GoalItemDeliveryStatus status) {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(CONTRIBUTION_ID)
                .goalId(3L)
                .studentId("usr-student-9538")
                .itemStatus(status)
                .build();
        when(goalContributionRepository.findById(CONTRIBUTION_ID)).thenReturn(Optional.of(contribution));
        return contribution;
    }

    private double failures() {
        return registry.get(GoalItemDeliveryMetrics.ITEM_DELIVERY_FAILED_METRIC)
                .tag(GoalItemDeliveryMetrics.CAUSE_TAG, GoalItemDeliveryMetrics.CAUSE_CREDIT_FAILED)
                .counter().count();
    }
}
