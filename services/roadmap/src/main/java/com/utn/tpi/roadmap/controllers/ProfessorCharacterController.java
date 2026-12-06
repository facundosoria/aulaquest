package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ProfessorCharacterDtos.ProfessorCharacterRequest;
import com.utn.tpi.roadmap.dtos.ProfessorCharacterDtos.ProfessorCharacterView;
import com.utn.tpi.roadmap.services.CourseOrganizationGuard;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.ProfessorCharacterService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Endpoints para gestionar el personaje 3D y diálogos del profesor.
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Professor character")
@SuppressWarnings("PMD.CommentSize")
public class ProfessorCharacterController {

    /** Servicio de personajes de profesor. */
    private final ProfessorCharacterService characterService;
    /** Cliente de pertenencia de cohorte a la organización. */
    private final CohortOwnershipClient ownership;
    /** Validador de matriculación de alumnos. */
    private final EnrollmentResolver enrollments;

    /**
     * Obtiene el personaje y frases configuradas del profesor autenticado.
     * Solo para docentes, gestores o administradores.
     *
     * @param professorId identificador del profesor autenticado
     * @return el personaje y diálogos configurados
     */
    @GetMapping("/professors/me/character")
    @RequirePermission(value = "roadmap.mentor.write", legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    @Operation(summary = "Obtener el personaje y diálogos del profesor autenticado")
    public ProfessorCharacterView myCharacter(@AuthenticationPrincipal UUID professorId) {
        return characterService.characterOf(professorId);
    }

    /**
     * Guarda o reemplaza el personaje y frases configuradas del profesor autenticado.
     *
     * @param professorId identificador del profesor autenticado
     * @param request datos del avatar y diálogos
     * @return el personaje guardado
     */
    @PutMapping("/professors/me/character")
    @RequirePermission(value = "roadmap.mentor.write", legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    @Operation(summary = "Guardar el personaje y diálogos del profesor")
    public ProfessorCharacterView saveMyCharacter(@AuthenticationPrincipal UUID professorId,
                                                  @Valid @RequestBody ProfessorCharacterRequest request) {
        return characterService.save(professorId, request);
    }

    /**
     * Devuelve los personajes y diálogos de todos los profesores
     * asignados a una cohorte para el mapa 3D.
     * Valida que la cohorte pertenezca a la organización
     * y que el alumno esté matriculado en ella.
     *
     * @param cohortId identificador de la cohorte
     * @param authentication contexto de autenticación
     * @return lista de personajes de profesores de la cohorte
     */
    @GetMapping({"/cohorts/{cohortId}/professors/characters", "/courses/{cohortId}/professors/characters"})
    @RequirePermission(value = "roadmap.mentor.read", legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR, Roles.STUDENT})
    @Operation(summary = "Obtener los personajes de los profesores asignados a una cohorte")
    public List<ProfessorCharacterView> cohortProfessorsCharacters(@PathVariable("cohortId") UUID cohortId,
                                                                  Authentication authentication) {
        CourseOrganizationGuard.requireVisible(ownership, cohortId);
        if (isStudent(authentication)) {
            if (authentication.getPrincipal() instanceof UUID studentId) {
                enrollments.requireEnrolled(cohortId, studentId);
            } else {
                throw new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", cohortId);
            }
        }
        return characterService.charactersOfCohort(cohortId);
    }

    private static boolean isStudent(Authentication authentication) {
        if (authentication == null) {
            return false;
        }
        boolean hasStudent = authentication.getAuthorities().stream()
                .anyMatch(a -> ("ROLE_" + Roles.STUDENT).equals(a.getAuthority()));
        boolean isStaff = Roles.isPlatformStaff(authentication)
                || authentication.getAuthorities().stream()
                .anyMatch(a -> ("ROLE_" + Roles.COURSE_PROFESSOR).equals(a.getAuthority()));
        return hasStudent && !isStaff;
    }
}
