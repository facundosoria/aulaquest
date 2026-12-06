package ar.edu.utn.frc.tup.p4.community.posts.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.TeacherValidationResponse;
import ar.edu.utn.frc.tup.p4.community.posts.services.TeacherValidationService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller giving and removing the official teacher seal of posts and
 * answers. Only teachers, managers and admins reach the content: the cohort
 * role must hold {@code VALIDATE_OFFICIALLY}.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}")
@Tag(name = "Teacher validation", description = "Sello de validacion oficial de la catedra")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class TeacherValidationController {

    /** Permission required to apply or remove a teacher validation mark. */
    private static final String CONTENT_MODERATE_PERMISSION = "community.content.moderate";

    /** HTTP 200 response code. */
    private static final String CODE_200 = "200";

    /** HTTP 401 response code. */
    private static final String CODE_401 = "401";

    /** HTTP 403 response code. */
    private static final String CODE_403 = "403";

    /** HTTP 404 response code. */
    private static final String CODE_404 = "404";

    /** HTTP 409 response code. */
    private static final String CODE_409 = "409";

    /** Unauthenticated response description. */
    private static final String UNAUTHENTICATED_DESC = "No autenticado";

    /** Forbidden response description. */
    private static final String FORBIDDEN_DESC = "Rol sin permiso para validar oficialmente";

    /** Read-only community response description. */
    private static final String READ_ONLY_DESC = "Comunidad de solo lectura";

    /** Teacher validation service. */
    private final TeacherValidationService teacherValidationService;

    /**
     * Constructs the controller with its domain service.
     *
     * @param pTeacherValidationService teacher validation service
     */
    public TeacherValidationController(final TeacherValidationService pTeacherValidationService) {
        this.teacherValidationService = pTeacherValidationService;
    }

    /**
     * Gives the teacher seal to a post. Idempotent.
     *
     * @param postId identifier of the post
     * @param principal authenticated user principal
     * @return the seal state of the post
     */
    @PostMapping("/posts/{postId}/validation")
    @RequirePermission(value = CONTENT_MODERATE_PERMISSION)
    @Operation(summary = "Dar el sello docente a una publicacion")
    @ApiResponses({
            @ApiResponse(responseCode = CODE_200, description = "Sello aplicado"),
            @ApiResponse(responseCode = CODE_401, description = UNAUTHENTICATED_DESC),
            @ApiResponse(responseCode = CODE_403, description = FORBIDDEN_DESC),
            @ApiResponse(responseCode = CODE_404, description = "Publicacion no encontrada"),
            @ApiResponse(responseCode = CODE_409, description = READ_ONLY_DESC)
    })
    public ResponseEntity<TeacherValidationResponse> validatePost(
            @PathVariable final UUID postId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(teacherValidationService.applyPostValidation(postId, true, principal));
    }

    /**
     * Removes the teacher seal from a post. Idempotent.
     *
     * @param postId identifier of the post
     * @param principal authenticated user principal
     * @return the seal state of the post
     */
    @DeleteMapping("/posts/{postId}/validation")
    @RequirePermission(value = CONTENT_MODERATE_PERMISSION)
    @Operation(summary = "Quitar el sello docente de una publicacion")
    @ApiResponses({
            @ApiResponse(responseCode = CODE_200, description = "Sello quitado"),
            @ApiResponse(responseCode = CODE_401, description = UNAUTHENTICATED_DESC),
            @ApiResponse(responseCode = CODE_403, description = FORBIDDEN_DESC),
            @ApiResponse(responseCode = CODE_404, description = "Publicacion no encontrada"),
            @ApiResponse(responseCode = CODE_409, description = READ_ONLY_DESC)
    })
    public ResponseEntity<TeacherValidationResponse> unvalidatePost(
            @PathVariable final UUID postId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(teacherValidationService.applyPostValidation(postId, false, principal));
    }

    /**
     * Gives the teacher seal to an answer. Idempotent.
     *
     * @param answerId identifier of the answer
     * @param principal authenticated user principal
     * @return the seal state of the answer
     */
    @PostMapping("/answers/{answerId}/validation")
    @RequirePermission(value = CONTENT_MODERATE_PERMISSION)
    @Operation(summary = "Dar el sello docente a una respuesta")
    @ApiResponses({
            @ApiResponse(responseCode = CODE_200, description = "Sello aplicado"),
            @ApiResponse(responseCode = CODE_401, description = UNAUTHENTICATED_DESC),
            @ApiResponse(responseCode = CODE_403, description = FORBIDDEN_DESC),
            @ApiResponse(responseCode = CODE_404, description = "Respuesta no encontrada"),
            @ApiResponse(responseCode = CODE_409, description = READ_ONLY_DESC)
    })
    public ResponseEntity<TeacherValidationResponse> validateAnswer(
            @PathVariable final UUID answerId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(teacherValidationService.applyAnswerValidation(answerId, true, principal));
    }

    /**
     * Removes the teacher seal from an answer. Idempotent.
     *
     * @param answerId identifier of the answer
     * @param principal authenticated user principal
     * @return the seal state of the answer
     */
    @DeleteMapping("/answers/{answerId}/validation")
    @RequirePermission(value = CONTENT_MODERATE_PERMISSION)
    @Operation(summary = "Quitar el sello docente de una respuesta")
    @ApiResponses({
            @ApiResponse(responseCode = CODE_200, description = "Sello quitado"),
            @ApiResponse(responseCode = CODE_401, description = UNAUTHENTICATED_DESC),
            @ApiResponse(responseCode = CODE_403, description = FORBIDDEN_DESC),
            @ApiResponse(responseCode = CODE_404, description = "Respuesta no encontrada"),
            @ApiResponse(responseCode = CODE_409, description = READ_ONLY_DESC)
    })
    public ResponseEntity<TeacherValidationResponse> unvalidateAnswer(
            @PathVariable final UUID answerId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(teacherValidationService.applyAnswerValidation(answerId, false, principal));
    }
}
