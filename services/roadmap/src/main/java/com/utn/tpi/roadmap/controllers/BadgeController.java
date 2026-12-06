package com.utn.tpi.roadmap.controllers;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.services.CourseOrganizationGuard;
import com.utn.tpi.roadmap.security.PlatformAccess;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.BadgeDtos.StudentBadges;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import com.utn.tpi.roadmap.services.StudentBadgeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Insignias del alumno en el curso (HU-22).
 */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@Tag(name = "Badges")
public class BadgeController {
    /** Staff or administrator access. */
    private final PlatformAccess access;

    /** Insignias ganadas y pendientes. */
    private final StudentBadgeService studentBadges;

    /** Permission check used when a staff member reads another student's badges. */
    private final RoadmapAuthorizationService authorization;

    /** Courses ownership and organization scope. */
    private final CohortOwnershipClient ownership;

    /**
     * Insignias ganadas y pendientes de un alumno en la cohorte (T-22.1).
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno consultado
     * @param viewerId authenticated viewer
     * @return ganadas con su fecha y pendientes con su criterio
     */
    @GetMapping("/courses/{courseId}/students/{studentId}/badges")
    @Operation(summary = "Insignias del alumno en el curso",
            description = "earned trae las ganadas con awardedAt, de la más reciente a la más vieja; pending, "
                    + "las que faltan con su criterio. Incluye las del sistema y las de la cohorte. "
                    + "Un alumno solo puede ver las propias; un profesor, las de su propia cohorte (403); "
                    + "ADMIN y GESTOR, las de cualquier cohorte.")
    public StudentBadges badges(@PathVariable("courseId") UUID courseCohortId, @PathVariable UUID studentId,
                                @AuthenticationPrincipal UUID viewerId) {
        CourseOrganizationGuard.requireVisible(ownership, courseCohortId);
        if (!studentId.equals(viewerId)) {
            authorization.requireBadgeRead();
            requireOwner(courseCohortId, viewerId);
        } else if (!access.canReadSelfProgress()) {
            authorization.requireStudentProgressRead();
        }
        return studentBadges.badgesOf(courseCohortId, studentId);
    }

    /**
     * Requires ADMIN, GESTOR or the cohort owner (T-22.1, finding 2).
     * @param courseCohortId cohorte consultada
     * @param professorId profesor autenticado
     */
    private void requireOwner(UUID courseCohortId, UUID professorId) {
        boolean staff = access.isPlatformStaff();
        if (!staff && !ownership.isOwner(professorId, courseCohortId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseCohortId);
        }
    }
}
