package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.StudentMandatoryAvailabilityEntity;
import com.utn.tpi.roadmap.events.RoadmapMandatoryAvailabilityPayload;
import com.utn.tpi.roadmap.events.outbox.OutboxService;
import com.utn.tpi.roadmap.repositories.StudentMandatoryAvailabilityRepository;
import com.utn.tpi.roadmap.services.MandatoryAvailabilityService.AvailabilityCounts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias de la escritura transaccional de disponibilidad (#252): el
 * cálculo corre después del lock y el evento solo se emite si los contadores
 * cambiaron.
 */
@ExtendWith(MockitoExtension.class)
class MandatoryAvailabilityWriterTest {

    @Mock
    private StudentMandatoryAvailabilityRepository availabilityRepository;

    @Mock
    private OutboxService outbox;

    private MandatoryAvailabilityWriter writer;

    private final UUID courseId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        writer = new MandatoryAvailabilityWriter(availabilityRepository, outbox);
    }

    @Test
    @DisplayName("Calcula después de bloquear la fila y persiste cuando no existía")
    void write_calculatesAfterLockAndPersists_whenNew() {
        AtomicBoolean calculated = new AtomicBoolean();
        when(availabilityRepository.findWithLockByCourseCohortIdAndStudentId(courseId, studentId))
                .thenAnswer(invocation -> {
                    assertThat(calculated).isFalse();
                    return Optional.empty();
                });
        Supplier<AvailabilityCounts> calculation = () -> {
            calculated.set(true);
            return new AvailabilityCounts(1, 2, 3);
        };

        writer.write(courseId, studentId, calculation);

        ArgumentCaptor<StudentMandatoryAvailabilityEntity> saved =
                ArgumentCaptor.forClass(StudentMandatoryAvailabilityEntity.class);
        verify(availabilityRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getMandatoryCompletedCount()).isEqualTo(1);
        assertThat(saved.getValue().getMandatoryAvailableCount()).isEqualTo(2);
        assertThat(saved.getValue().getOptionalAvailableCount()).isEqualTo(3);

        ArgumentCaptor<RoadmapMandatoryAvailabilityPayload> payload =
                ArgumentCaptor.forClass(RoadmapMandatoryAvailabilityPayload.class);
        verify(outbox).enqueue(
                eq(OutboxService.ROADMAP_MANDATORY_AVAILABILITY_CHANGED),
                eq(OutboxService.AGGREGATE_STUDENT),
                eq(studentId),
                eq(courseId),
                eq(studentId),
                payload.capture()
        );
        assertThat(payload.getValue().mandatoryCompletedCount()).isEqualTo(1);
        assertThat(payload.getValue().mandatoryAvailableCount()).isEqualTo(2);
        assertThat(payload.getValue().optionalAvailableCount()).isEqualTo(3);
    }

    @Test
    @DisplayName("No persiste ni emite si los contadores no cambiaron")
    void write_deduplicates_whenCountsUnchanged() {
        StudentMandatoryAvailabilityEntity existing = entity(1, 2, 3);
        when(availabilityRepository.findWithLockByCourseCohortIdAndStudentId(courseId, studentId))
                .thenReturn(Optional.of(existing));

        writer.write(courseId, studentId, () -> new AvailabilityCounts(1, 2, 3));

        verify(availabilityRepository, never()).saveAndFlush(any());
        verify(outbox, never()).enqueue(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Actualiza y emite si los contadores cambiaron")
    void write_updatesAndEmits_whenCountsChanged() {
        StudentMandatoryAvailabilityEntity existing = entity(0, 0, 0);
        when(availabilityRepository.findWithLockByCourseCohortIdAndStudentId(courseId, studentId))
                .thenReturn(Optional.of(existing));

        writer.write(courseId, studentId, () -> new AvailabilityCounts(1, 1, 0));

        verify(availabilityRepository).saveAndFlush(existing);
        assertThat(existing.getMandatoryCompletedCount()).isEqualTo(1);
        assertThat(existing.getMandatoryAvailableCount()).isEqualTo(1);
        verify(outbox).enqueue(
                eq(OutboxService.ROADMAP_MANDATORY_AVAILABILITY_CHANGED),
                eq(OutboxService.AGGREGATE_STUDENT),
                eq(studentId),
                eq(courseId),
                eq(studentId),
                any(RoadmapMandatoryAvailabilityPayload.class)
        );
    }

    @Test
    @DisplayName("Reconoce el unique de disponibilidad con el sufijo que agrega H2")
    void detectsUniqueViolationWithH2IndexSuffix() {
        assertThat(MandatoryAvailabilityWriter.isAvailabilityConstraintViolation(
                violation("public.uq_student_mandatory_availability_INDEX_3"))).isTrue();
        assertThat(MandatoryAvailabilityWriter.isAvailabilityConstraintViolation(
                violation("uq_student_mandatory_availability"))).isTrue();
    }

    @Test
    @DisplayName("No confunde otra restricción con el unique de disponibilidad")
    void ignoresOtherConstraintViolations() {
        assertThat(MandatoryAvailabilityWriter.isAvailabilityConstraintViolation(
                violation("fk_student_course"))).isFalse();
    }

    private static DataIntegrityViolationException violation(String constraint) {
        return new DataIntegrityViolationException("duplicate key",
                new org.hibernate.exception.ConstraintViolationException(
                        "duplicate key", new SQLException("duplicate key"), constraint));
    }

    private StudentMandatoryAvailabilityEntity entity(int completed, int available, int optional) {
        return StudentMandatoryAvailabilityEntity.builder()
                .courseCohortId(courseId)
                .studentId(studentId)
                .mandatoryCompletedCount(completed)
                .mandatoryAvailableCount(available)
                .optionalAvailableCount(optional)
                .occurredAt(Instant.now().minusSeconds(3600))
                .build();
    }
}
