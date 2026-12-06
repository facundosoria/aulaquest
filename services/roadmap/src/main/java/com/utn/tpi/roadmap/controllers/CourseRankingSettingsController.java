package com.utn.tpi.roadmap.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RankingSettings;
import com.utn.tpi.roadmap.dtos.RankingDtos.RankingView;
import com.utn.tpi.roadmap.services.CourseOrganizationGuard;
import com.utn.tpi.roadmap.services.CourseRankingSettingsService;
import com.utn.tpi.roadmap.services.RankingService;
import com.utn.tpi.roadmap.services.StudentRankingDisclosure;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Administración de la configuración del ranking de una cohorte. */
@RestController
@RequiredArgsConstructor
@RequestMapping("${app.api.private-path}/courses/{courseId}/ranking/settings")
public class CourseRankingSettingsController {

    /** Guardado de los ajustes por cohorte. */
    private final CourseRankingSettingsService settings;
    /** Permiso de administración de la cohorte. */
    private final CohortOwnershipClient ownership;
    /** Proyección compartida por la vista del alumno y la vista previa. */
    private final RankingService ranking;

    /** Misma divulgación que la vista real del alumno. */
    private final StudentRankingDisclosure disclosure;

    /**
     * Obtiene los ajustes efectivos de la cohorte.
     * @param courseId cohorte consultada
     * @param userId profesor autenticado
     * @return ajustes guardados o valores por defecto
     */
    @GetMapping
    @RequirePermission(value = "roadmap.ranking-settings.write", legacyRoles = {"PROFESSOR"})
    public RankingSettings get(@PathVariable("courseId") UUID courseId, @AuthenticationPrincipal UUID userId) {
        requireOwner(userId, courseId);
        return ranking.settingsOf(courseId);
    }

    /**
     * Calcula una vista con datos reales y ajustes aún sin guardar.
     * @param courseId cohorte consultada
     * @param studentId alumno activo de la cohorte
     * @param userId profesor autenticado
     * @param request ajustes de la vista previa
     * @return vista del alumno
     */
    @PostMapping("/preview/{studentId}")
    @RequirePermission(value = "roadmap.ranking-settings.write", legacyRoles = {"PROFESSOR"})
    @ApiResponse(responseCode = "200", description = "Vista previa del alumno", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "409", description = "ranking.order-requires-primary si se pide SCORE sin principal",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "503", description = "ranking.unavailable si no se puede leer la vista previa",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    public RankingView preview(@PathVariable("courseId") UUID courseId,
                                      @PathVariable("studentId") UUID studentId,
                                      @AuthenticationPrincipal UUID userId,
                                      @Valid @RequestBody RankingSettings request) {
        requireOwner(userId, courseId);
        return disclosure.disclose(ranking.preview(courseId, studentId, request),
                request.hiddenFieldsFor(request.visibility()));
    }

    /**
     * Guarda los ajustes de la cohorte.
     * @param courseId cohorte administrada
     * @param userId profesor autenticado
     * @param request ajustes a guardar
     * @return ajustes guardados
     */
    @PutMapping
    @RequirePermission(value = "roadmap.ranking-settings.write", legacyRoles = {"PROFESSOR"})
    @Operation(summary = "Guarda la configuración del ranking", description = "Cambiar el orden oficial requiere "
            + "roadmap.course-roadmaps.write. Si el curso no tiene roadmap principal, solo se admite el orden XP.")
    @ApiResponse(responseCode = "200", description = "Ajustes guardados", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "409", description = "course.archived o ranking.order-requires-primary",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = ProblemDetail.class)))
    public RankingSettings put(@PathVariable("courseId") UUID courseId, @AuthenticationPrincipal UUID userId,
                               @Valid @RequestBody RankingSettings request) {
        requireOwner(userId, courseId);
        if (ownership.isArchived(courseId)) {
            throw new ApiException(HttpStatus.CONFLICT, "course.archived", courseId);
        }
        return settings.save(courseId, request);
    }

    private void requireOwner(UUID userId, UUID courseId) {
        CourseOrganizationGuard.requireVisible(ownership, courseId);
        if (!ownership.isOwner(userId, courseId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "course.not-owner", courseId);
        }
    }
}
