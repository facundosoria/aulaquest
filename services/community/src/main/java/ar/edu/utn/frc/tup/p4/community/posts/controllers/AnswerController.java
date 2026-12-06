package ar.edu.utn.frc.tup.p4.community.posts.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAnswerResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostDetailResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.ThreadAnswerResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateAnswerRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.VoteRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.VoteResponse;
import ar.edu.utn.frc.tup.p4.community.posts.services.AnswerService;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostService;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostThreadAuthorService;
import ar.edu.utn.frc.tup.p4.community.posts.services.VoteService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for managing answer modifications and soft deletion.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}/answers")
@Tag(name = "Answers", description = "Endpoints de modificacion y eliminacion de respuestas")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class AnswerController {

    /** HTTP 401 response code. */
    private static final String CODE_401 = "401";

    /** HTTP 403 response code. */
    private static final String CODE_403 = "403";

    /** HTTP 404 response code. */
    private static final String CODE_404 = "404";

    /** HTTP 409 response code. */
    private static final String CODE_409 = "409";

    /** HTTP 422 response code. */
    private static final String CODE_422 = "422";

    /** Unauthenticated response description. */
    private static final String UNAUTHENTICATED_DESC = "No autenticado";

    /** Answer not found response description. */
    private static final String NOT_FOUND_DESC = "Respuesta no encontrada";

    /** Default answers page size when re-fetching updated post thread. */
    public static final int DEFAULT_ANSWERS_PAGE_SIZE = 50;

    /** Domain service for answers. */
    private final AnswerService answerService;

    /** Vote service domain component. */
    private final VoteService voteService;

    /** Post query service for thread detail assembly. */
    private final PostService postService;

    /** Author names resolver service. */
    private final PostThreadAuthorService threadAuthors;

    /**
     * Constructs AnswerController with required domain services.
     *
     * @param pAnswerService answers domain service
     * @param pVoteService vote domain service
     * @param pPostService post query service
     * @param pThreadAuthors thread author resolution service
     */
    public AnswerController(final AnswerService pAnswerService,
                            final VoteService pVoteService,
                            final PostService pPostService,
                            final PostThreadAuthorService pThreadAuthors) {
        this.answerService = pAnswerService;
        this.voteService = pVoteService;
        this.postService = pPostService;
        this.threadAuthors = pThreadAuthors;
    }

    /**
     * Partially updates an answer's markdown content.
     *
     * @param answerId unique identifier of the answer
     * @param request payload containing updated content_markdown
     * @param principal authenticated user principal
     * @return updated answer representation with author
     */
    @PatchMapping("/{answerId}")
    @RequirePermission(value = "community.answer.write")
    @Operation(summary = "Modificar parcialmente una respuesta")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Respuesta modificada exitosamente"),
            @ApiResponse(responseCode = "400", description = "Peticion mal formada"),
            @ApiResponse(responseCode = CODE_401, description = UNAUTHENTICATED_DESC),
            @ApiResponse(responseCode = CODE_403, description = "No autorizado para modificar la respuesta"),
            @ApiResponse(responseCode = CODE_404, description = NOT_FOUND_DESC),
            @ApiResponse(responseCode = CODE_409, description = "Estado bloqueado, foro archivado o comunidad de solo lectura"),
            @ApiResponse(responseCode = CODE_422, description = "Cuerpo de solicitud invalido")
    })
    public ResponseEntity<ThreadAnswerResponse> updateAnswer(
            @PathVariable final UUID answerId,
            @Valid @RequestBody final UpdateAnswerRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        final PostAnswerResponse response = answerService.updateAnswer(
                answerId, request, UserIdentity.from(principal));
        return ResponseEntity.ok(threadAuthors.withAuthorName(response));
    }

    /**
     * Soft deletes an answer by marking is_deleted = true.
     *
     * @param answerId unique identifier of the answer
     * @param principal authenticated user principal
     * @return 204 No Content
     */
    @DeleteMapping("/{answerId}")
    @RequirePermission(value = "community.answer.write")
    @Operation(summary = "Borrar logicamente una respuesta")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Respuesta eliminada exitosamente"),
            @ApiResponse(responseCode = CODE_401, description = UNAUTHENTICATED_DESC),
            @ApiResponse(responseCode = CODE_403, description = "No autorizado para eliminar la respuesta"),
            @ApiResponse(responseCode = CODE_404, description = NOT_FOUND_DESC),
            @ApiResponse(responseCode = CODE_409, description = "Foro archivado o comunidad de solo lectura")
    })
    public ResponseEntity<Void> deleteAnswer(
            @PathVariable final UUID answerId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        answerService.deleteAnswer(answerId, UserIdentity.from(principal));
        return ResponseEntity.noContent().build();
    }

    /**
     * Submits, changes or cancels a vote on an answer.
     *
     * @param answerId unique identifier of the answer
     * @param request vote request payload
     * @param principal authenticated user principal
     * @return updated vote counts and active vote
     */
    @PutMapping("/{answerId}/vote")
    @RequirePermission(value = "community.vote.write")
    @Operation(summary = "Votar una respuesta (toggle)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Voto procesado exitosamente"),
            @ApiResponse(responseCode = CODE_401, description = UNAUTHENTICATED_DESC),
            @ApiResponse(responseCode = CODE_403, description = "Acceso denegado a la cohorte"),
            @ApiResponse(responseCode = CODE_404, description = NOT_FOUND_DESC),
            @ApiResponse(responseCode = CODE_409, description = "Publicacion bloqueada, foro archivado o comunidad de solo lectura"),
            @ApiResponse(responseCode = CODE_422, description = "Auto-voto no permitido o valor invalido")
    })
    public ResponseEntity<VoteResponse> voteAnswer(
            @PathVariable final UUID answerId,
            @Valid @RequestBody final VoteRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        final VoteResponse response = voteService.voteAnswer(answerId, request, UserIdentity.from(principal));
        return ResponseEntity.ok(response);
    }

    /**
     * Accepts, toggles off, or replaces the accepted answer of a question post.
     * Only the author of the question is allowed to accept an answer.
     *
     * @param answerId unique identifier of the answer
     * @param page answers page index (default 0)
     * @param size answers page size (default 50)
     * @param principal authenticated user principal
     * @return updated post thread details with the new state of answers
     */
    @PostMapping("/{answerId}/accept")
    @RequirePermission(value = "community.answer.write")
    @Operation(summary = "Aceptar o desmarcar una respuesta como solucion")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Respuesta aceptada o desmarcada exitosamente"),
            @ApiResponse(responseCode = CODE_401, description = UNAUTHENTICATED_DESC),
            @ApiResponse(responseCode = CODE_403, description = "Solo el autor de la pregunta puede aceptar una respuesta"),
            @ApiResponse(responseCode = CODE_404, description = NOT_FOUND_DESC),
            @ApiResponse(responseCode = CODE_409, description = "Publicacion bloqueada, foro archivado o comunidad de solo lectura"),
            @ApiResponse(responseCode = CODE_422, description = "Auto-aceptacion no permitida o parametros de paginacion invalidos")
    })
    public ResponseEntity<PostDetailResponse> acceptAnswer(
            @PathVariable final UUID answerId,
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "page must be greater than or equal to 0") final int page,
            @RequestParam(defaultValue = "50")
            @Min(value = 1, message = "size must be greater than or equal to 1")
            @Max(value = PostController.MAX_PAGE_SIZE, message = "size must be less than or equal to 100") final int size,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        final UserIdentity user = UserIdentity.from(principal);
        final UUID postId = answerService.acceptAnswer(answerId, user);
        final PostDetailResponse response = postService.getPostThread(
                postId, page, size, user, false);
        return ResponseEntity.ok(threadAuthors.withAuthorNames(response));
    }
}
