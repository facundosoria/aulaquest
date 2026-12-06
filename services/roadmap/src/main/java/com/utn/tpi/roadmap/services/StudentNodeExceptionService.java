package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.StudentNodeExceptionDtos.Request;
import com.utn.tpi.roadmap.dtos.StudentNodeExceptionDtos.Response;
import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.repositories.StudentNodeExceptionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Excepciones por alumno de un nodo: reabren un desafío a un alumno con cierre
 * propio y/o intentos permitidos propios (reemplazan los del nodo; no se suman).
 * El gate las lee por alumno y Roadmap sigue siendo el dueño de la ventana.
 *
 * <p>Las validaciones de cohorte y de dueño se hacen en el controlador, igual que
 * en la edición de nodos. Este servicio valida el contenido de la excepción.</p>
 */
@Service
@RequiredArgsConstructor
public class StudentNodeExceptionService {

    /** Excepciones persistidas. */
    private final StudentNodeExceptionRepository exceptions;

    /** Matrícula local de la cohorte; no consulta a Courses. */
    private final EnrollmentResolver enrollmentResolver;

    /** Reloj de la aplicación: el futuro de {@code available_until} se mide con él. */
    private final Clock clock;

    /** Recalcula contadores después de confirmar el cambio de excepción. */
    private final MandatoryAvailabilityEvents availabilityEvents;

    /**
     * Excepciones vivas del nodo.
     * @param nodeId nodo
     * @return las excepciones vivas, en orden de alta
     */
    @Transactional(readOnly = true)
    public List<Response> listOf(UUID nodeId) {
        return exceptions.findByNodeIdOrderByCreatedAtAsc(nodeId).stream()
                .map(Response::of)
                .toList();
    }

    /**
     * @param courseCohortId cohorte del nodo
     * @param nodeId nodo reabierto
     * @param studentId alumno beneficiado
     * @param req valores de la excepción
     * @param professorId profesor que escribe
     * @return la excepción; 400 sin valores o fecha no futura, 422 sin matrícula
     */
    @Transactional
    public Response upsert(UUID courseCohortId, UUID nodeId, UUID studentId, Request req, UUID professorId) {
        Instant now = Instant.now(clock);
        String note = blankToNull(req.note());
        if (req.availableUntil() == null && req.allowedRetries() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "student-exception.empty", nodeId);
        }
        if (req.availableUntil() != null && !req.availableUntil().isAfter(now)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "student-exception.until-not-future", nodeId);
        }
        if (!enrollmentResolver.isLocallyEnrolled(courseCohortId, studentId)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "student-exception.student-not-enrolled",
                    studentId);
        }
        // Una fila dada de baja vuelve a estar viva antes de buscar la vigente.
        exceptions.restoreDeleted(nodeId, studentId);
        StudentNodeExceptionEntity entity = exceptions.findByNodeIdAndStudentId(nodeId, studentId)
                .orElseGet(() -> StudentNodeExceptionEntity.create(courseCohortId, nodeId, studentId,
                        professorId, now));
        entity.update(req.availableUntil(), req.allowedRetries(), note, professorId, now);
        try {
            Response saved = Response.of(exceptions.saveAndFlush(entity));
            availabilityEvents.request(courseCohortId, studentId);
            return saved;
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, e, "student-exception.concurrent-save", nodeId);
        }
    }

    /**
     * Quita la excepción del alumno. Idempotente: sin fila viva no hace nada.
     * @param nodeId nodo
     * @param studentId alumno
     * @param professorId profesor que la quita (auditoría)
     */
    @Transactional
    public void revoke(UUID nodeId, UUID studentId, UUID professorId) {
        Optional<StudentNodeExceptionEntity> live = exceptions.findByNodeIdAndStudentId(nodeId, studentId);
        live.ifPresent(entity -> {
            entity.revoke(professorId, Instant.now(clock));
            availabilityEvents.request(entity.getCourseCohortId(), studentId);
        });
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
