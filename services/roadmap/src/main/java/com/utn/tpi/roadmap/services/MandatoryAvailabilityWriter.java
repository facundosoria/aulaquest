package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.StudentMandatoryAvailabilityEntity;
import com.utn.tpi.roadmap.events.RoadmapMandatoryAvailabilityPayload;
import com.utn.tpi.roadmap.events.outbox.OutboxService;
import com.utn.tpi.roadmap.repositories.StudentMandatoryAvailabilityRepository;
import com.utn.tpi.roadmap.services.MandatoryAvailabilityService.AvailabilityCounts;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Persiste el estado de disponibilidad y encola su evento en una transacción
 * propia (#252). La fila se bloquea antes de calcular: una recalculación
 * concurrente nunca guarda una foto anterior al lock sobre una más nueva.
 */
@Component
@RequiredArgsConstructor
@Slf4j
@SuppressWarnings("PMD.CommentSize")
class MandatoryAvailabilityWriter {

    /** Unique que protege la primera emisión por cohorte y alumno. */
    private static final String UNIQUE_AVAILABILITY_CONSTRAINT = "uq_student_mandatory_availability";

    /** Repositorio de disponibilidad deduplicada. */
    private final StudentMandatoryAvailabilityRepository availabilityRepository;

    /** Servicio de outbox transaccional para emisión de eventos. */
    private final OutboxService outbox;

    /**
     * Bloquea la fila del par cohorte/alumno, calcula los contadores con el lock
     * tomado y persiste solo si cambiaron. Si la fila no existe, la inserta; la
     * carrera de dos primeras inserciones la resuelve el unique y el llamador
     * reintenta en una transacción nueva.
     *
     * @param courseCohortId cohorte escolar
     * @param studentId estudiante
     * @param calculation cálculo que debe ejecutarse después del lock
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    void write(UUID courseCohortId, UUID studentId, Supplier<AvailabilityCounts> calculation) {
        Optional<StudentMandatoryAvailabilityEntity> existing = availabilityRepository
                .findWithLockByCourseCohortIdAndStudentId(courseCohortId, studentId);
        AvailabilityCounts counts = calculation.get();

        Instant now = Instant.now();
        if (existing.isPresent()) {
            StudentMandatoryAvailabilityEntity entity = existing.get();
            if (!hasCountsChanged(entity, counts)) {
                log.debug("Disponibilidad sin cambios para estudiante {} en cohorte {}", studentId, courseCohortId);
                return;
            }
            updateExistingEntity(entity, counts, now);
        } else {
            createNewEntity(courseCohortId, studentId, counts, now);
        }

        enqueueAvailabilityChangedEvent(courseCohortId, studentId, counts, now);
    }

    /**
     * Indica si la violación es el unique de disponibilidad y no otra
     * restricción de la tabla.
     *
     * @param ex violación de integridad
     * @return true si corresponde al unique de cohorte y alumno
     */
    static boolean isAvailabilityConstraintViolation(DataIntegrityViolationException ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof org.hibernate.exception.ConstraintViolationException cve) {
                if (cve.getConstraintName() == null || cve.getConstraintName().isBlank()) {
                    return cve.getSQLException() != null
                            && "23505".equals(cve.getSQLException().getSQLState());
                }
                String raw = cve.getConstraintName().trim().replace("\"", "");
                String token = raw.split("\\s+")[0];
                int dotIndex = token.lastIndexOf('.');
                String name = dotIndex >= 0 ? token.substring(dotIndex + 1) : token;
                // H2 agrega el sufijo _INDEX_n al índice que crea para el unique.
                return UNIQUE_AVAILABILITY_CONSTRAINT.equalsIgnoreCase(name)
                        || name.length() > UNIQUE_AVAILABILITY_CONSTRAINT.length()
                        && name.regionMatches(true, 0, UNIQUE_AVAILABILITY_CONSTRAINT, 0,
                                UNIQUE_AVAILABILITY_CONSTRAINT.length())
                        && name.charAt(UNIQUE_AVAILABILITY_CONSTRAINT.length()) == '_';
            }
            current = current.getCause();
        }
        return false;
    }

    private boolean hasCountsChanged(StudentMandatoryAvailabilityEntity entity, AvailabilityCounts counts) {
        return entity.getMandatoryCompletedCount() != counts.mandatoryCompletedCount()
                || entity.getMandatoryAvailableCount() != counts.mandatoryAvailableCount()
                || entity.getOptionalAvailableCount() != counts.optionalAvailableCount();
    }

    private void updateExistingEntity(StudentMandatoryAvailabilityEntity entity,
                                      AvailabilityCounts counts, Instant now) {
        entity.setMandatoryCompletedCount(counts.mandatoryCompletedCount());
        entity.setMandatoryAvailableCount(counts.mandatoryAvailableCount());
        entity.setOptionalAvailableCount(counts.optionalAvailableCount());
        entity.setOccurredAt(now);
        availabilityRepository.saveAndFlush(entity);
    }

    private void createNewEntity(UUID courseCohortId, UUID studentId,
                                 AvailabilityCounts counts, Instant now) {
        StudentMandatoryAvailabilityEntity entity = StudentMandatoryAvailabilityEntity.builder()
                .courseCohortId(courseCohortId)
                .studentId(studentId)
                .mandatoryCompletedCount(counts.mandatoryCompletedCount())
                .mandatoryAvailableCount(counts.mandatoryAvailableCount())
                .optionalAvailableCount(counts.optionalAvailableCount())
                .occurredAt(now)
                .build();
        availabilityRepository.saveAndFlush(entity);
    }

    private void enqueueAvailabilityChangedEvent(UUID courseCohortId, UUID studentId,
                                                 AvailabilityCounts counts, Instant now) {
        RoadmapMandatoryAvailabilityPayload payload = new RoadmapMandatoryAvailabilityPayload(
                studentId,
                courseCohortId,
                counts.mandatoryCompletedCount(),
                counts.mandatoryAvailableCount(),
                counts.optionalAvailableCount(),
                now
        );
        outbox.enqueue(
                OutboxService.ROADMAP_MANDATORY_AVAILABILITY_CHANGED,
                OutboxService.AGGREGATE_STUDENT,
                studentId,
                courseCohortId,
                studentId,
                payload
        );
        log.info("Disponibilidad emitida para estudiante {} en cohorte {}: completados={}, disponibles={}, opcionales={}",
                studentId, courseCohortId, counts.mandatoryCompletedCount(), counts.mandatoryAvailableCount(),
                counts.optionalAvailableCount());
    }
}
