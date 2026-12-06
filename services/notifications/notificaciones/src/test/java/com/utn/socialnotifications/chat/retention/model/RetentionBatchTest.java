package com.utn.socialnotifications.chat.retention.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.utn.socialnotifications.chat.model.RetentionClass;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The life of a retention batch: one per course and class, from vigente to anonymized. */
class RetentionBatchTest {

    private static final Instant T0 = Instant.parse("2026-10-01T00:00:00Z");
    private static final Instant UNTIL = Instant.parse("2031-10-01T00:00:00Z");

    private final UUID course = UUID.randomUUID();

    @Test
    void aCourseAndClassAlwaysNameTheSameBatch() {
        final RetentionBatch batch = batch(T0);

        assertThat(batch.getId()).isEqualTo(RetentionBatch.generateBatchId(course, RetentionClass.ACADEMIC))
                .isNotEqualTo(RetentionBatch.generateBatchId(course, RetentionClass.SOCIAL));
        assertThat(batch).isEqualTo(batch(T0.plusSeconds(1))).hasSameHashCodeAs(batch(T0))
                .isNotEqualTo(new RetentionBatch(course, RetentionClass.SOCIAL, "COURSE_GROUP", UNTIL,
                        RetentionStatus.VIGENTE, null, T0))
                .isNotEqualTo("batch");
        assertThat(batch.getCourseId()).isEqualTo(course);
        assertThat(batch.getOrganizationId()).isNull();
        assertThat(batch.getRetentionClass()).isEqualTo(RetentionClass.ACADEMIC);
        assertThat(batch.getChannelType()).isEqualTo("STUDENT_TEACHER");
        assertThat(batch.getRetentionUntil()).isEqualTo(UNTIL);
        assertThat(batch.getState()).isEqualTo(RetentionStatus.VIGENTE);
        assertThat(batch.getCreatedAt()).isEqualTo(T0);
        assertThat(batch.getUpdatedAt()).isEqualTo(T0);
    }

    @Test
    void withoutATimestampItIsCreatedNow() {
        final Instant before = Instant.now();

        assertThat(batch(null).getCreatedAt()).isAfterOrEqualTo(before);
    }

    @Test
    void theIdNeedsACourseAndAClass() {
        assertThrows(NullPointerException.class, () -> RetentionBatch.generateBatchId(null, RetentionClass.SOCIAL));
        assertThrows(NullPointerException.class, () -> RetentionBatch.generateBatchId(course, null));
    }

    @Test
    void pendingKeepsTheFirstDayItWaited() {
        final RetentionBatch batch = batch(T0);
        final Instant first = T0.plusSeconds(10);

        batch.markPendingDecision(first);
        batch.markPendingDecision(first.plusSeconds(10));

        assertThat(batch.getState()).isEqualTo(RetentionStatus.PENDIENTE_DE_DECISION);
        assertThat(batch.getPendingSince()).isEqualTo(first);
        assertThat(batch.getUpdatedAt()).isEqualTo(first.plusSeconds(10));
    }

    @Test
    void pendingWithoutATimeUsesNow() {
        final RetentionBatch batch = batch(T0);

        batch.markPendingDecision(null);

        assertThat(batch.getPendingSince()).isNotNull();
        assertThat(batch.getUpdatedAt()).isAfter(T0);
    }

    @Test
    void anExtensionIsDecidedByAnAdminAndClearsTheWait() {
        final RetentionBatch batch = batch(T0);
        final UUID admin = UUID.randomUUID();
        final Instant later = UNTIL.plusSeconds(86_400);
        batch.markPendingDecision(T0.plusSeconds(1));

        batch.markExtended(later, admin, "auditoría", T0.plusSeconds(2));

        assertThat(batch.getState()).isEqualTo(RetentionStatus.VIGENTE);
        assertThat(batch.getRetentionUntil()).isEqualTo(later);
        assertThat(batch.getNewRetentionUntil()).isEqualTo(later);
        assertThat(batch.getPendingSince()).isNull();
        assertThat(batch.getDecidedBy()).isEqualTo(admin);
        assertThat(batch.getDecidedAt()).isEqualTo(T0.plusSeconds(2));
        assertThat(batch.getDecision()).isEqualTo(RetentionDecisionAction.EXTENDED);
        assertThat(batch.getReason()).isEqualTo("auditoría");
    }

    @Test
    void aSystemExtensionHasNoAuthorAndNeedsADate() {
        final RetentionBatch batch = batch(T0);

        batch.markExtended(UNTIL.plusSeconds(1), null);

        assertThat(batch.getDecidedBy()).isNull();
        assertThat(batch.getDecidedAt()).isNotNull();
        assertThrows(NullPointerException.class, () -> batch.markExtended(null, T0));
    }

    @Test
    void anonymizationIsRequestedThenDone() {
        final RetentionBatch batch = batch(T0);
        final UUID admin = UUID.randomUUID();

        batch.markAnonymizationRequested(admin, "vencido", T0.plusSeconds(5));

        assertThat(batch.getState()).isEqualTo(RetentionStatus.ANONIMIZACION_EN_CURSO);
        assertThat(batch.getDecision()).isEqualTo(RetentionDecisionAction.ANONYMIZATION_REQUESTED);
        assertThat(batch.getDecidedAt()).isEqualTo(T0.plusSeconds(5));

        batch.markAnonymized(T0.plusSeconds(6));
        assertThat(batch.getState()).isEqualTo(RetentionStatus.ANONIMIZADO);
        assertThat(batch.getUpdatedAt()).isEqualTo(T0.plusSeconds(6));
    }

    @Test
    void withoutATimeTheDecisionsUseNow() {
        final RetentionBatch batch = batch(T0);

        batch.markAnonymizationRequested(null, null, null);
        batch.markAnonymized(null);

        assertThat(batch.getDecidedAt()).isAfter(T0);
        assertThat(batch.getUpdatedAt()).isAfter(T0);
    }

    @Test
    void jpaAndTheBackfillSetTheFieldsDirectly() {
        final RetentionBatch batch = batch(T0);
        final UUID admin = UUID.randomUUID();

        batch.setChannelType("COURSE_GROUP");
        batch.setRetentionUntil(UNTIL.plusSeconds(1));
        batch.setPendingSince(T0);
        batch.setDecidedBy(admin);
        batch.setDecidedAt(T0);
        batch.setDecision(RetentionDecisionAction.EXTENDED);
        batch.setReason("manual");
        batch.setNewRetentionUntil(UNTIL);

        assertThat(batch.getChannelType()).isEqualTo("COURSE_GROUP");
        assertThat(batch.getRetentionUntil()).isEqualTo(UNTIL.plusSeconds(1));
        assertThat(batch.getPendingSince()).isEqualTo(T0);
        assertThat(batch.getDecidedBy()).isEqualTo(admin);
        assertThat(batch.getDecidedAt()).isEqualTo(T0);
        assertThat(batch.getDecision()).isEqualTo(RetentionDecisionAction.EXTENDED);
        assertThat(batch.getReason()).isEqualTo("manual");
        assertThat(batch.getNewRetentionUntil()).isEqualTo(UNTIL);
    }

    private RetentionBatch batch(final Instant at) {
        return new RetentionBatch(course, RetentionClass.ACADEMIC, "STUDENT_TEACHER", UNTIL,
                RetentionStatus.VIGENTE, null, at);
    }
}
