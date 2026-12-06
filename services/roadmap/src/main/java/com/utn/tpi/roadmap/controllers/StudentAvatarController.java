package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.StudentAvatarDtos.StudentAvatarRequest;
import com.utn.tpi.roadmap.dtos.StudentAvatarDtos.StudentAvatarView;
import com.utn.tpi.roadmap.dtos.StudentPetDto;
import com.utn.tpi.roadmap.services.StudentAvatarService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Avatar 3D del alumno (#203). El avatar es global: uno solo por alumno y
 * compartido por todos sus cursos. Los endpoints por curso se mantienen por
 * compatibilidad y exigen matricula activa; los globales no.
 *
 * <p>El alumno sale de {@code X-User-Id}; nunca de la URL ni del body
 * (T-01.7). Solo STUDENT y solo el propio.</p>
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Student avatar")
@SuppressWarnings("PMD.CommentSize")
public class StudentAvatarController {

    /** Permission to read the student avatar and pet. */
    private static final String AVATAR_READ = "roadmap.avatar.read";

    /** Permission to save the student avatar. */
    private static final String AVATAR_WRITE = "roadmap.avatar.write";


    /** Logica del avatar global. */
    private final StudentAvatarService avatarService;

    /**
     * Avatar global del alumno, o {@code null} si todavia no guardo uno.
     * @param studentId X-User-Id que puso el Gateway
     * @return el avatar guardado
     */
    @GetMapping("/students/me/avatar")
    @RequirePermission(value = AVATAR_READ, legacyRoles = {Roles.STUDENT})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Avatar 3D global del alumno",
            description = "Uno por alumno, compartido por todos sus cursos. "
                    + "Se migra el avatar por curso mas reciente si todavia no hay uno global.")
    public StudentAvatarView globalAvatar(@AuthenticationPrincipal UUID studentId) {
        return new StudentAvatarView(avatarService.globalAvatarOf(studentId).orElse(null));
    }

    /**
     * Guarda o reemplaza el avatar global del alumno.
     * @param studentId X-User-Id que puso el Gateway
     * @param request estructura completa del front
     * @return el avatar guardado
     */
    @PutMapping("/students/me/avatar")
    @RequirePermission(value = AVATAR_WRITE, legacyRoles = {Roles.STUDENT})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Guardar el avatar 3D global del alumno",
            description = "Reemplazo completo de la estructura del front. "
                    + "El cambio se ve en todos los cursos.")
    public StudentAvatarView saveGlobal(@AuthenticationPrincipal UUID studentId,
                                        @Valid @RequestBody StudentAvatarRequest request) {
        return new StudentAvatarView(avatarService.saveGlobal(studentId, request.avatar()));
    }

    /**
     * Avatar del alumno en el curso. Es el mismo avatar global; el curso solo
     * se usa para exigir matricula activa.
     * @param courseId curso de la URL
     * @param studentId X-User-Id que puso el Gateway
     * @return el avatar guardado
     */
    @GetMapping("/courses/{courseId}/students/me/avatar")
    @RequirePermission(value = AVATAR_READ, legacyRoles = {Roles.STUDENT})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Avatar 3D del alumno en el curso (compatibilidad)",
            description = "Devuelve el mismo avatar global. 403 student.not-enrolled sin matricula activa.")
    public StudentAvatarView avatar(@PathVariable UUID courseId, @AuthenticationPrincipal UUID studentId) {
        return new StudentAvatarView(avatarService.avatarOf(courseId, studentId).orElse(null));
    }

    /**
     * Guarda o reemplaza el avatar del alumno desde una pantalla de curso. Es
     * el mismo avatar global; el curso solo se usa para exigir matricula.
     * @param courseId curso de la URL
     * @param studentId X-User-Id que puso el Gateway
     * @param request estructura completa del front
     * @return el avatar guardado
     */
    @PutMapping("/courses/{courseId}/students/me/avatar")
    @RequirePermission(value = AVATAR_WRITE, legacyRoles = {Roles.STUDENT})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Guardar el avatar 3D del alumno desde un curso (compatibilidad)",
            description = "Reemplazo completo del avatar global. 403 student.not-enrolled sin matricula.")
    public StudentAvatarView save(@PathVariable UUID courseId, @AuthenticationPrincipal UUID studentId,
                                  @Valid @RequestBody StudentAvatarRequest request) {
        return new StudentAvatarView(avatarService.save(courseId, studentId, request.avatar()));
    }

    /**
     * Mascota del alumno para el modo arcade (HU74). El avatar es global.
     * @param courseId curso de la URL
     * @param studentId X-User-Id que puso el Gateway
     * @return mascota y variante o null
     */
    @GetMapping("/courses/{courseId}/students/me/pet")
    @RequirePermission(value = AVATAR_READ, legacyRoles = {Roles.STUDENT})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Mascota del alumno en el curso",
            description = "Devuelve la mascota del avatar global. pet null si no tiene o no eligio.")
    public StudentPetDto pet(@PathVariable UUID courseId, @AuthenticationPrincipal UUID studentId) {
        return avatarService.petOf(courseId, studentId);
    }

    /**
     * Mascota global del alumno para el modo arcade (HU74).
     * @param studentId X-User-Id que puso el Gateway
     * @return mascota y variante o null
     */
    @GetMapping("/students/me/pet")
    @RequirePermission(value = AVATAR_READ, legacyRoles = {Roles.STUDENT})
    @PreAuthorize(Roles.PERSONS_ONLY)
    @Operation(summary = "Mascota global del alumno",
            description = "Devuelve la mascota del avatar global, sin depender del curso.")
    public StudentPetDto petGlobal(@AuthenticationPrincipal UUID studentId) {
        return avatarService.petOfGlobal(studentId);
    }
}
