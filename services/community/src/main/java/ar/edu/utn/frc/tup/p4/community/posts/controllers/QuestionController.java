package ar.edu.utn.frc.tup.p4.community.posts.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateQuestionRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.QuestionResponse;
import ar.edu.utn.frc.tup.p4.community.posts.services.QuestionService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Publishes validated questions in existing cohort forums. */
@RestController
@RequestMapping("${app.api.private-path:/api/community}/forums/{forumId}/posts")
@Tag(name = "Posts", description = "Endpoints de consulta e interaccion con publicaciones")
public class QuestionController {

    /** Authorized, transactional publication. */
    private final QuestionService service;

    /**
     * Creates the controller.
     * @param questionService publication service
     */
    public QuestionController(final QuestionService questionService) {
        this.service = questionService;
    }

    /**
     * Publishes one question with canonical tags.
     * @param forumId existing target forum
     * @param request validated user-editable fields
     * @param principal gateway user identity
     * @return the created OPEN question
     */
    @PostMapping
    @RequirePermission(value = "community.post.write")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Publish a question in an existing forum")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Pregunta publicada"),
            @ApiResponse(responseCode = "400", description = "JSON o forumId mal formado"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Sin permiso para publicar en la cohorte"),
            @ApiResponse(responseCode = "404", description = "Foro no encontrado"),
            @ApiResponse(responseCode = "409", description = "Foro archivado o comunidad en solo lectura"),
            @ApiResponse(responseCode = "422", description = "Campos de la pregunta invalidos")
    })
    public QuestionResponse create(@PathVariable final UUID forumId,
            @Valid @RequestBody final CreateQuestionRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return service.create(forumId, request, principal);
    }
}
