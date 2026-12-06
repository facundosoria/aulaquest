package com.utn.tpi.roadmap.security;

import com.utn.tpi.roadmap.common.security.ServiceIdentity;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Autorización de personas sobre una cohorte. Centraliza el ownership que
 * comparten progreso, nodos y ventana de desafío para que la regla sea una
 * sola: ADMIN/GESTOR y servicios técnicos pasan; un profesor solo entra a sus
 * cohortes; el alumno se valida antes de llamar acá.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CohortOwnershipGuard {

    /** Dueño de la cohorte (Courses/Tema 02). */
    private final CohortOwnershipClient ownership;

    /** Permission-based staff and administrator access. */
    private final PlatformAccess access;

    /**
     * Exige dueño para cualquier persona que no sea ADMIN/GESTOR. Los
     * servicios técnicos ya vienen autorizados por scope en {@code SecurityConfig}.
     * @param courseCohortId cohorte consultada
     * @param authentication identidad del Gateway
     * @throws ApiException 403 si la persona no es dueña
     */
    public void requireCohortViewer(UUID courseCohortId, Authentication authentication) {
        if (authentication.getPrincipal() instanceof ServiceIdentity) {
            return;
        }
        boolean admin = access.isCohortAdmin();
        UUID userId = authentication.getPrincipal() instanceof UUID id ? id : null;
        if (!admin && (userId == null || !ownership.isOwner(userId, courseCohortId))) {
            throw forbidden(courseCohortId);
        }
    }

    /**
     * Exige dueño solo cuando el actor es {@code PROFESSOR}. ADMIN, GESTOR y
     * servicios técnicos conservan el acceso de staff.
     * @param courseCohortId cohorte consultada
     * @param authentication identidad del Gateway
     * @throws ApiException 403 si el profesor no es dueño
     */
    public void requireProfessorOwner(UUID courseCohortId, Authentication authentication) {
        if (authentication.getPrincipal() instanceof ServiceIdentity
                || access.isPlatformStaff()
                || (!access.isGraphEditor() && access.isStudentSelf())) {
            return;
        }
        UUID professorId = authentication.getPrincipal() instanceof UUID id ? id : null;
        if (professorId == null || !ownership.isOwner(professorId, courseCohortId)) {
            throw forbidden(courseCohortId);
        }
    }

    private static ApiException forbidden(UUID courseCohortId) {
        return new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
    }

}
