package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.CourseMentorDtos.CourseMentorRequest;
import com.utn.tpi.roadmap.dtos.CourseMentorDtos.CourseMentorView;
import com.utn.tpi.roadmap.services.CourseMentorService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Personaje guía del curso (HU-69, T-69.2): nombre y aspecto de Hernán por curso.
 * Lo lee cualquier usuario del curso (el mundo lo dibuja); lo cambia el PROFESSOR dueño
 * del curso, ADMIN o GESTOR.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Course mentor")
@SuppressWarnings("PMD.CommentSize")
public class CourseMentorController {

    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Lógica del personaje guía. */
    private final CourseMentorService mentorService;

    /** Dueño de la cohorte (Courses). */
    private final CohortOwnershipClient ownership;

    /**
     * Personaje guía del curso, con null donde va el valor por defecto.
     * @param courseId curso de la URL
     * @return nombre y aspecto
     */
    @GetMapping("/courses/{courseId}/mentor")
    @RequirePermission(value = "roadmap.mentor.read", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    @Operation(summary = "Personaje guía del curso (Hernán)",
            description = "Nombre y aspecto que eligió el profesor. Null = valor por defecto: "
                    + "«Hernán» y su aspecto por defecto.")
    public CourseMentorView mentor(@PathVariable UUID courseId) {
        com.utn.tpi.roadmap.services.CourseOrganizationGuard.requireVisible(ownership, courseId);
        return mentorService.mentorOf(courseId);
    }

    /**
     * Guarda el personaje guía del curso (reemplazo completo).
     * @param courseId curso de la URL
     * @param userId X-User-Id que puso el Gateway
     * @param request nombre y aspecto
     * @return el personaje guardado
     */
    @PutMapping("/courses/{courseId}/mentor")
    @RequirePermission(value = "roadmap.mentor.write", legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"})
    @Operation(summary = "Guardar el personaje guía del curso",
            description = "Reemplazo completo. Nombre en blanco o null vuelve a «Hernán»; aspecto null "
                    + "vuelve al de por defecto. 403 course.not-owner si el profesor no es el dueño.")
    public CourseMentorView save(@PathVariable UUID courseId, @AuthenticationPrincipal UUID userId,
                                 @Valid @RequestBody CourseMentorRequest request) {
        requireOwner(courseId, userId);
        return mentorService.save(courseId, request.name(), request.look(), userId);
    }

    /**
     * Dueño de la cohorte, ADMIN o GESTOR: 403 al ajeno, 503 sin Courses.
     * @param courseCohortId cohorte
     * @param professorId profesor autenticado
     */
    private void requireOwner(UUID courseCohortId, UUID professorId) {
        com.utn.tpi.roadmap.services.CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        boolean staff = access.isCohortManager();
        if (!staff && !ownership.isOwner(professorId, courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
        }
    }
}
