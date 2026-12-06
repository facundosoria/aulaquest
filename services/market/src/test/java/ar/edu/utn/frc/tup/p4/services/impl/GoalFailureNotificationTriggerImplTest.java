package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCoinsOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.services.GoalNotificationPublisher;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for {@link GoalFailureNotificationTriggerImpl} (US-9479 T02 / Task-9560).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("GoalFailureNotificationTriggerImpl: delegates failure notifications to publisher")
class GoalFailureNotificationTriggerImplTest {

    @Mock
    private GoalNotificationPublisher goalNotificationPublisher;

    @InjectMocks
    private GoalFailureNotificationTriggerImpl trigger;

    @Test
    @DisplayName("onGoalFailedWithRefund: delegates to publisher when policy is REFUND")
    void onGoalFailedWithRefund_withRefundPolicy_delegatesToPublisher() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(10L)
                .courseId("COURSE-1")
                .title("Meta Refund")
                .onFailure(GoalFailurePolicy.REFUND)
                .build();

        trigger.onGoalFailedWithRefund(goal);

        verify(goalNotificationPublisher).goalFailed(goal);
    }

    @Test
    @DisplayName("onGoalFailedWithRefund: throws IllegalArgumentException when policy is FORFEIT")
    void onGoalFailedWithRefund_withForfeitPolicy_throwsIllegalArgumentException() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(10L)
                .courseId("COURSE-1")
                .title("Meta Forfeit")
                .onFailure(GoalFailurePolicy.FORFEIT)
                .build();

        assertThatThrownBy(() -> trigger.onGoalFailedWithRefund(goal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Cannot trigger refund failure notification for goal with FORFEIT policy");

        verify(goalNotificationPublisher, never()).goalFailed(goal);
    }

    @Test
    @DisplayName("onGoalFailedWithRefund: throws NullPointerException when goal is null")
    void onGoalFailedWithRefund_nullGoal_throwsNullPointerException() {
        assertThatThrownBy(() -> trigger.onGoalFailedWithRefund(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("goal must not be null");

        verify(goalNotificationPublisher, never()).goalFailed(null);
    }

    @Test
    @DisplayName("onGoalFailedWithForfeit: delegates to publisher when policy is FORFEIT")
    void onGoalFailedWithForfeit_withForfeitPolicy_delegatesToPublisher() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(20L)
                .courseId("COURSE-1")
                .title("Meta Forfeit")
                .onFailure(GoalFailurePolicy.FORFEIT)
                .build();

        trigger.onGoalFailedWithForfeit(goal);

        verify(goalNotificationPublisher).goalFailed(goal);
    }

    @Test
    @DisplayName("onGoalFailedWithForfeit: throws IllegalArgumentException when policy is REFUND")
    void onGoalFailedWithForfeit_withRefundPolicy_throwsIllegalArgumentException() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(20L)
                .courseId("COURSE-1")
                .title("Meta Refund")
                .onFailure(GoalFailurePolicy.REFUND)
                .build();

        assertThatThrownBy(() -> trigger.onGoalFailedWithForfeit(goal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Cannot trigger forfeit failure notification for goal with REFUND policy");

        verify(goalNotificationPublisher, never()).goalFailed(goal);
    }

    @Test
    @DisplayName("onForfeitRefunded: notifies a FORFEIT goal as REFUNDED (#374)")
    void onForfeitRefunded_withForfeitPolicy_notifiesRefunded() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(20L)
                .onFailure(GoalFailurePolicy.FORFEIT)
                .build();

        trigger.onForfeitRefunded(goal);

        verify(goalNotificationPublisher).goalFailed(goal, GoalCoinsOutcome.REFUNDED);
    }

    @Test
    @DisplayName("onForfeitRefunded: throws IllegalArgumentException when policy is REFUND")
    void onForfeitRefunded_withRefundPolicy_throws() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(20L)
                .onFailure(GoalFailurePolicy.REFUND)
                .build();

        assertThatThrownBy(() -> trigger.onForfeitRefunded(goal))
                .isInstanceOf(IllegalArgumentException.class);

        verify(goalNotificationPublisher, never()).goalFailed(goal, GoalCoinsOutcome.REFUNDED);
    }

    @Test
    @DisplayName("onGoalFailedWithForfeit: throws NullPointerException when goal is null")
    void onGoalFailedWithForfeit_nullGoal_throwsNullPointerException() {
        assertThatThrownBy(() -> trigger.onGoalFailedWithForfeit(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("goal must not be null");

        verify(goalNotificationPublisher, never()).goalFailed(null);
    }

    @Test
    @DisplayName("onGoalCancelled: delegates to publisher with PROFESSOR cancel reason")
    void onGoalCancelled_withValidGoal_delegatesToPublisherWithProfessorReason() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(30L)
                .courseId("COURSE-1")
                .title("Meta Cancel")
                .onFailure(GoalFailurePolicy.REFUND)
                .build();

        trigger.onGoalCancelled(goal);

        verify(goalNotificationPublisher).goalCancelled(goal, GoalCancelReason.PROFESSOR);
    }

    @Test
    @DisplayName("onGoalCancelledByCourseArchive: delegates to publisher with COURSE_ARCHIVED cancel reason")
    void onGoalCancelledByCourseArchive_withValidGoal_delegatesToPublisherWithCourseArchivedReason() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(31L)
                .courseId("COURSE-1")
                .title("Meta Curso Archivado")
                .onFailure(GoalFailurePolicy.REFUND)
                .build();

        trigger.onGoalCancelledByCourseArchive(goal);

        verify(goalNotificationPublisher).goalCancelled(goal, GoalCancelReason.COURSE_ARCHIVED);
    }

    @Test
    @DisplayName("onGoalCancelledByCourseArchive: rejects a null goal")
    void onGoalCancelledByCourseArchive_withNullGoal_throwsNullPointerException() {
        assertThatThrownBy(() -> trigger.onGoalCancelledByCourseArchive(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("goal must not be null");

        verify(goalNotificationPublisher, never()).goalCancelled(any(), any());
    }

    @Test
    @DisplayName("onGoalCancelled: rejects a null goal")
    void onGoalCancelled_withNullGoal_throwsNullPointerException() {
        assertThatThrownBy(() -> trigger.onGoalCancelled(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("goal must not be null");

        verify(goalNotificationPublisher, never()).goalCancelled(any(), any());
    }

    @Test
    @DisplayName("onGoalCancelled: propagates publisher exception to roll back cancellation")
    void onGoalCancelled_whenPublisherThrows_propagatesException() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(30L)
                .courseId("COURSE-1")
                .title("Meta Cancel")
                .onFailure(GoalFailurePolicy.REFUND)
                .build();
        doThrow(new RuntimeException("Simulated publisher error"))
                .when(goalNotificationPublisher).goalCancelled(eq(goal), eq(GoalCancelReason.PROFESSOR));

        assertThatThrownBy(() -> trigger.onGoalCancelled(goal))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Simulated publisher error");

        verify(goalNotificationPublisher).goalCancelled(goal, GoalCancelReason.PROFESSOR);
    }
}
