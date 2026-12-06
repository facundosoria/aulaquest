package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.services.CourseOrganizationGuard;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.recovery.StudentStreamService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

/**
 * SSE del alumno matriculado (#508). Avisa que cambió su ranking o sus insignias, para que la pantalla vuelva
 * a pedirlas sin recargar. Los avisos solo invalidan: no llevan datos ni ids de otros alumnos.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Student events")
@SuppressWarnings("PMD.CommentSize")
public class StudentEventsController {

    /** Conexiones SSE de los alumnos. */
    private final StudentStreamService stream;

    /** Courses: organización de la cohorte. */
    private final CohortOwnershipClient ownership;

    /** Matrícula activa del alumno. */
    private final EnrollmentResolver enrollments;

    /**
     * Abre el stream del alumno autenticado en la cohorte.
     * @param courseCohortId cohorte (Courses; en la URL es {@code courseId})
     * @param studentId alumno autenticado
     * @return el stream
     */
    @GetMapping(value = "/courses/{courseId}/students/me/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {"STUDENT"})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Eventos del alumno autenticado en el curso",
            description = "SSE (text/event-stream). Exige matrícula activa (403 student.not-enrolled). Eventos: "
                    + "connected al abrir; ranking_changed cuando cambió el ranking del curso; badges_changed "
                    + "con change=awarded cuando el alumno ganó una insignia, o change=catalog cuando cambió el "
                    + "catálogo del curso. Solo invalidan: no llevan datos, el front vuelve a pedir el recurso.")
    public SseEmitter events(@PathVariable("courseId") UUID courseCohortId,
                             @AuthenticationPrincipal UUID studentId) {
        CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        enrollments.requireEnrolled(courseCohortId, studentId);
        return stream.subscribe(courseCohortId, studentId);
    }
}
