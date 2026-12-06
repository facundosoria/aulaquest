package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseParticipantsClient;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Aplica en Roadmap los eventos de ciclo de vida de Courses/Tema-02
 * ({@code courses.lifecycle}): alta y baja de matrícula, y archivado de
 * cohorte. Reprocesar un evento no tiene otro efecto: el archivado es un flag,
 * y alta y baja se aplican solo si no hay un evento más nuevo. Esa comparación
 * también cubre el desorden: Courses crea otra matrícula al reinscribir, con
 * otra clave Kafka, y sin orden entre claves una baja vieja llegaría tarde.
 * <p>Además reconcilia por lote la matrícula contra Courses cuando un evento
 * no llegó (fallback pull de HU-48, T9), reutilizando el mismo upsert.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseCohortSyncService {

    /** Roadmaps vigentes. */
    private final RoadmapRepository roadmaps;

    /** Lote de matrículas validadas de Courses (fallback pull, HU-48 T9). */
    private final CourseParticipantsClient participants;

    /** Disponibilidad de desafíos para Tema 11 (#252). */
    private final MandatoryAvailabilityEvents mandatoryAvailability;

    /** Escritura de matrículas, separada de la lectura remota. */
    private final CohortEnrollmentWriter enrollmentWriter;

    /** Foto corta del lote, compartida por los pedidos de una misma cohorte. */
    private final CohortEnrollmentSnapshots enrollmentSnapshots;

    /**
     * Constructor con inyección de dependencias.
     *
     * @param roadmapRepo roadmaps vigentes
     * @param participantsClient lote de matrículas validadas
     * @param availabilityService disponibilidad de desafíos (#252)
     * @param writer escritura de matrículas
     * @param snapshots foto corta del lote
     */
    public CourseCohortSyncService(
            RoadmapRepository roadmapRepo,
            CourseParticipantsClient participantsClient,
            MandatoryAvailabilityEvents availabilityService,
            CohortEnrollmentWriter writer,
            CohortEnrollmentSnapshots snapshots
    ) {
        this.roadmaps = roadmapRepo;
        this.participants = participantsClient;
        this.mandatoryAvailability = availabilityService;
        this.enrollmentWriter = writer;
        this.enrollmentSnapshots = snapshots;
    }

    /**
     * Marca al estudiante como inscripto en la cohorte (alta idempotente).
     * Si la fila no existe todavía (Roadmap se entera antes que Courses
     * termine de propagar el resto de sus eventos) la crea con vidas/XP iniciales.
     * Un alta más vieja que el último hecho aplicado no cambia nada, así que
     * tampoco pide el recálculo de disponibilidad.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @param occurredAt momento del hecho en Courses
     */
    @Transactional
    public void enrollStudent(UUID courseCohortId, UUID studentId, Instant occurredAt) {
        if (enrollmentWriter.activateFromEvent(courseCohortId, studentId, occurredAt)) {
            mandatoryAvailability.request(courseCohortId, studentId);
        }
    }

    /**
     * Trae de Courses, en un solo lote, las matrículas validadas de la cohorte
     * y las refleja en {@code student_course} (fallback pull HU-48, T9). Se usa
     * cuando el alumno no figura inscripto y el evento pudo haberse perdido.
     * Lee sin abrir una transacción propia y delega la escritura en
     * {@link CohortEnrollmentWriter}: si Courses falla, no se escribe nada. Con
     * una foto vigente o una lectura en curso no vuelve a leer ni a escribir
     * ({@link CohortEnrollmentSnapshots}). Lo leído vale como un hecho del momento
     * en que empezó la lectura: no deshace una baja que llegó mientras se leía, y
     * una baja reentregada más vieja no deshace lo que Courses acaba de confirmar.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param requestedStudentId alumno que disparó la reconciliación
     * @return los {@code studentId} con matrícula validada que Courses reportó
     * @throws com.utn.tpi.roadmap.clients.courses.ParticipantsUnavailableException si Courses no responde
     */
    public Set<UUID> pullCohortEnrollments(UUID courseCohortId, UUID requestedStudentId) {
        return enrollmentSnapshots.load(courseCohortId, () -> {
            Instant readAt = Instant.now();
            Set<UUID> studentIds = participants.validatedStudentIds(courseCohortId);
            enrollmentWriter.reflectBatch(courseCohortId, studentIds, requestedStudentId, readAt);
            return studentIds;
        });
    }

    /**
     * Marca al estudiante como no inscripto en la cohorte (baja idempotente).
     * Si no hay fila, deja una inactiva: el alta de esa matrícula puede llegar
     * después y no debe activarlo.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante
     * @param occurredAt momento del hecho en Courses
     */
    @Transactional
    public void unenrollStudent(UUID courseCohortId, UUID studentId, Instant occurredAt) {
        enrollmentWriter.deactivateFromEvent(courseCohortId, studentId, occurredAt);
    }

    /**
     * Marca como archivados todos los roadmaps de la cohorte, no solo el
     * principal (HT-17): ninguno queda editable en un curso archivado.
     * Idempotente; si la cohorte todavía no tiene roadmap no hace nada.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     */
    @Transactional
    public void archiveCohort(UUID courseCohortId) {
        List<RoadmapEntity> cohortRoadmaps = roadmaps.findAllByCourseCohortId(courseCohortId);
        cohortRoadmaps.forEach(roadmap -> roadmap.setArchived(true));
        roadmaps.saveAll(cohortRoadmaps);
    }
}
