package com.utn.socialnotifications.chat.retention.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.utn.socialnotifications.chat.model.RetentionClass;
import java.time.Instant;
import java.time.Period;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link ChannelRetention} lifecycle state machine and invariants (HU 5/2 - T01, BR-01..BR-04).
 */
class ChannelRetentionStateTest {

    private static final UUID CHANNEL_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant ARCHIVED_AT = Instant.parse("2026-10-15T10:00:00Z");
    private static final Instant STARTED_AT = Instant.parse("2026-10-15T10:00:00Z");
    private static final Instant EXPIRES_AT = Instant.parse("2031-10-15T10:00:00Z");
    private static final String PERIOD = "P5Y";

    private ChannelRetention retention;

    @BeforeEach
    void setUp() {
        retention = new ChannelRetention(
                CHANNEL_ID,
                COURSE_ID,
                ChannelRetentionType.STUDENT_TEACHER,
                ARCHIVED_AT,
                EXPIRES_AT,
                PERIOD,
                RetentionClass.ACADEMIC
        );
    }

    @Test
    void initialStatusIsVigenteAndFieldsArePreserved() {
        assertThat(retention.getChannelId()).isEqualTo(CHANNEL_ID);
        assertThat(retention.getCourseId()).isEqualTo(COURSE_ID);
        assertThat(retention.getChannelType()).isEqualTo(ChannelRetentionType.STUDENT_TEACHER);
        assertThat(retention.getCourseArchivedAt()).isEqualTo(ARCHIVED_AT);
        assertThat(retention.getRetentionStartedAt()).isEqualTo(ARCHIVED_AT);
        assertThat(retention.getRetentionExpiresAt()).isEqualTo(EXPIRES_AT);
        assertThat(retention.getRetentionPeriod()).isEqualTo(PERIOD);
        assertThat(retention.getRetentionStatus()).isEqualTo(RetentionStatus.VIGENTE);
    }

    @Test
    void nonAcademicChannelCreationIsRejected() {
        assertThatThrownBy(() -> new ChannelRetention(
                CHANNEL_ID,
                COURSE_ID,
                ChannelRetentionType.STUDENT_TEACHER,
                ARCHIVED_AT,
                EXPIRES_AT,
                PERIOD,
                RetentionClass.SOCIAL
        )).isInstanceOf(InvalidRetentionChannelException.class)
          .hasMessageContaining("only ACADEMIC channels are permitted");

        assertThatThrownBy(() -> new ChannelRetention(
                CHANNEL_ID,
                COURSE_ID,
                ChannelRetentionType.TEACHER_TEACHER,
                ARCHIVED_AT,
                EXPIRES_AT,
                PERIOD,
                RetentionClass.AI
        )).isInstanceOf(InvalidRetentionChannelException.class)
          .hasMessageContaining("only ACADEMIC channels are permitted");
    }

    @Test
    void validLifecycleFromVigenteToPendingDecisionToExtendedToVigente() {
        // VIGENTE -> PENDIENTE_DE_DECISION
        retention.markPendingDecision();
        assertThat(retention.getRetentionStatus()).isEqualTo(RetentionStatus.PENDIENTE_DE_DECISION);

        // PENDIENTE_DE_DECISION -> EXTENDIDO
        retention.markExtended();
        assertThat(retention.getRetentionStatus()).isEqualTo(RetentionStatus.EXTENDIDO);

        // EXTENDIDO -> VIGENTE (con nuevo plazo)
        Instant newExpiresAt = Instant.parse("2033-10-15T10:00:00Z");
        retention.registerNewPeriod("P2Y", newExpiresAt);
        assertThat(retention.getRetentionStatus()).isEqualTo(RetentionStatus.VIGENTE);
        assertThat(retention.getRetentionPeriod()).isEqualTo("P2Y");
        assertThat(retention.getRetentionExpiresAt()).isEqualTo(newExpiresAt);
    }

    @Test
    void validLifecycleFromPendingDecisionToAnonymized() {
        retention.markPendingDecision();
        retention.markAnonymized();
        assertThat(retention.getRetentionStatus()).isEqualTo(RetentionStatus.ANONIMIZADO);
    }

    @Test
    void invalidTransitionsFromVigenteAreRejected() {
        assertThatThrownBy(() -> retention.markExtended())
                .isInstanceOf(InvalidRetentionStateTransitionException.class)
                .hasMessageContaining("cannot transition from VIGENTE to EXTENDIDO");

        assertThatThrownBy(() -> retention.markAnonymized())
                .isInstanceOf(InvalidRetentionStateTransitionException.class)
                .hasMessageContaining("cannot transition from VIGENTE to ANONIMIZADO");

        assertThatThrownBy(() -> retention.registerNewPeriod("P1Y", Instant.now()))
                .isInstanceOf(InvalidRetentionStateTransitionException.class)
                .hasMessageContaining("cannot transition from VIGENTE to VIGENTE");
    }

    @Test
    void invalidTransitionsFromPendingDecisionAreRejected() {
        retention.markPendingDecision();

        assertThatThrownBy(() -> retention.markPendingDecision())
                .isInstanceOf(InvalidRetentionStateTransitionException.class);

        assertThatThrownBy(() -> retention.registerNewPeriod("P1Y", Instant.now()))
                .isInstanceOf(InvalidRetentionStateTransitionException.class);
    }

    @Test
    void invalidTransitionsFromExtendedAreRejected() {
        retention.markPendingDecision();
        retention.markExtended();

        assertThatThrownBy(() -> retention.markPendingDecision())
                .isInstanceOf(InvalidRetentionStateTransitionException.class);

        assertThatThrownBy(() -> retention.markExtended())
                .isInstanceOf(InvalidRetentionStateTransitionException.class);

        assertThatThrownBy(() -> retention.markAnonymized())
                .isInstanceOf(InvalidRetentionStateTransitionException.class);
    }

    @Test
    void terminalStateAnonymizedRejectsAllTransitions() {
        retention.markPendingDecision();
        retention.markAnonymized();

        assertThatThrownBy(() -> retention.markPendingDecision())
                .isInstanceOf(InvalidRetentionStateTransitionException.class);

        assertThatThrownBy(() -> retention.markExtended())
                .isInstanceOf(InvalidRetentionStateTransitionException.class);

        assertThatThrownBy(() -> retention.markAnonymized())
                .isInstanceOf(InvalidRetentionStateTransitionException.class);

        assertThatThrownBy(() -> retention.registerNewPeriod("P1Y", Instant.now()))
                .isInstanceOf(InvalidRetentionStateTransitionException.class);
    }

    @Test
    void equalityIsBasedOnChannelId() {
        ChannelRetention other = new ChannelRetention(
                CHANNEL_ID,
                UUID.randomUUID(),
                ChannelRetentionType.TEACHER_TEACHER,
                ARCHIVED_AT,
                EXPIRES_AT,
                PERIOD,
                RetentionClass.ACADEMIC
        );

        assertThat(retention).isEqualTo(other);
        assertThat(retention.hashCode()).isEqualTo(other.hashCode());
    }

    @Test
    void isDueForWarningCorrectlyIdentifiesWindow() {
        final Period warningWindow = Period.ofDays(90);
        final Instant warningStartsAt = EXPIRES_AT.atZone(java.time.ZoneOffset.UTC).minus(warningWindow).toInstant();

        assertThat(retention.isDueForWarning(warningStartsAt.minusSeconds(86400), warningWindow)).isFalse();
        assertThat(retention.isDueForWarning(warningStartsAt, warningWindow)).isTrue();
        assertThat(retention.isDueForWarning(EXPIRES_AT.minusSeconds(30L * 86400), warningWindow)).isTrue();
        assertThat(retention.isDueForWarning(EXPIRES_AT, warningWindow)).isFalse();
        assertThat(retention.isDueForWarning(EXPIRES_AT.plusSeconds(86400), warningWindow)).isFalse();

        retention.markWarningSent(warningStartsAt);
        assertThat(retention.isDueForWarning(warningStartsAt, warningWindow)).isFalse();
    }
}
