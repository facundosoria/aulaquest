package ar.edu.utn.frc.tup.p4.community.posts.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateAnswerRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAnswerResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostDetailResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.ThreadAnswerResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdatePostRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.VoteRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.VoteResponse;
import ar.edu.utn.frc.tup.p4.community.posts.services.AnswerService;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostEditService;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for community post thread operations.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}/posts")
@Tag(name = "Posts", description = "Endpoints de consulta e interaccion con publicaciones")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class PostController {

    /** Maximum allowed page size for post thread answers. */
    public static final int MAX_PAGE_SIZE = 100;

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

    /** Post not found response description. */
    private static final String NOT_FOUND_DESC = "Publicacion no encontrada";

    /** Post service domain component. */
    private final PostService postService;

    /** Answer service domain component. */
    private final AnswerService answerService;

    /** Post edit and deletion service component. */
    private final PostEditService postEditService;

    /** Vote service domain component. */
    private final VoteService voteService;

    /** Author names of a thread, resolved after its transaction (HU-C5.1). */
    private final PostThreadAuthorService threadAuthors;

    /**
     * Constructs a PostController with domain services.
     *
     * @param pPostService post service
     * @param pAnswerService answer service
     * @param pPostEditService post edit service
     * @param pVoteService vote service
     * @param pThreadAuthors author names of a thread
     */
    public PostController(final PostService pPostService,
                          final AnswerService pAnswerService,
                          final PostEditService pPostEditService,
                          final VoteService pVoteService,
                          final PostThreadAuthorService pThreadAuthors) {
        this.postService = pPostService;
        this.answerService = pAnswerService;
        this.postEditService = pPostEditService;
        this.voteService = pVoteService;
        this.threadAuthors = pThreadAuthors;
    }

    /**
     * Retrieves the complete thread of a post with ordered answers.
     *
     * @param postId unique identifier of the post
     * @param page answers page index (default 0)
     * @param size answers page size (default 50)
     * @param principal authenticated user principal
     * @return post thread details
     */
    @GetMapping("/{postId}")
    @RequirePermission(value = "community.post.read")
    @Operation(summary = "Obtener el hilo completo de una publicacion")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Hilo obtenido exitosamente"),
            @ApiResponse(responseCode = CODE_401, description = UNAUTHENTICATED_DESC),
            @ApiResponse(responseCode = CODE_404, description = "Publicacion no encontrada o no visible"),
            @ApiResponse(responseCode = CODE_422, description = "Parametros de paginacion invalidos")
    })
    public ResponseEntity<PostDetailResponse> getPostThread(
            @PathVariable UUID postId,
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "page must be greater than or equal to 0") int page,
            @RequestParam(defaultValue = "50")
            @Min(value = 1, message = "size must be greater than or equal to 1")
            @Max(value = MAX_PAGE_SIZE, message = "size must be less than or equal to 100") int size,
            @AuthenticationPrincipal GatewayPrincipal principal) {
        PostDetailResponse response = postService.getPostThread(
                postId, page, size, UserIdentity.from(principal));
        // Names are resolved here, once getPostThread's transaction committed:
        // the users-service call never holds a database transaction.
        return ResponseEntity.ok(threadAuthors.withAuthorNames(response));
    }

    /**
     * Submits an answer to a post thread.
     *
     * @param postId unique identifier of the post
     * @param request answer creation payload
     * @param principal authenticated user principal
     * @return created answer response
     */
    @PostMapping("/{postId}/answers")
    @RequirePermission(value = "community.answer.write")
    @Operation(summary = "Responder a una publicacion")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Respuesta creada exitosamente"),
            @ApiResponse(responseCode = "400", description = "Peticion mal formada"),
            @ApiResponse(responseCode = CODE_401, description = UNAUTHENTICATED_DESC),
            @ApiResponse(responseCode = CODE_403, description = "No autorizado o sin membresia en la cohorte"),
            @ApiResponse(responseCode = CODE_404, description = NOT_FOUND_DESC),
            @ApiResponse(responseCode = CODE_409, description = "Conflicto por estado de la publicacion, foro archivado o comunidad"),
            @ApiResponse(responseCode = CODE_422, description = "Cuerpo de solicitud invalido")
    })
    public ResponseEntity<ThreadAnswerResponse> createAnswer(
            @PathVariable UUID postId,
            @Valid @RequestBody CreateAnswerRequest request,
            @AuthenticationPrincipal GatewayPrincipal principal) {
        PostAnswerResponse response = answerService.createAnswer(
                postId, request, UserIdentity.from(principal));
        return ResponseEntity.status(HttpStatus.CREATED).body(threadAuthors.withAuthorName(response));
    }

    /**
     * Partially updates a post title, tags or content.
     *
     * @param postId unique identifier of the post
     * @param page answers page index (default 0)
     * @param size answers page size (default 50)
     * @param request partial update request payload
     * @param principal authenticated user principal
     * @return updated post thread details
     */
    @PatchMapping("/{postId}")
    @RequirePermission(value = "community.post.write")
    @Operation(summary = "Modificar parcialmente una publicacion")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Publicacion modificada exitosamente"),
            @ApiResponse(responseCode = "400", description = "Peticion mal formada"),
            @ApiResponse(responseCode = CODE_401, description = UNAUTHENTICATED_DESC),
            @ApiResponse(responseCode = CODE_403, description = "No autorizado para modificar la publicacion"),
            @ApiResponse(responseCode = CODE_404, description = NOT_FOUND_DESC),
            @ApiResponse(responseCode = CODE_409, description = "Conflicto por estado, foro archivado o comunidad de solo lectura"),
            @ApiResponse(responseCode = CODE_422, description = "Cuerpo de solicitud invalido")
    })
    public ResponseEntity<PostDetailResponse> updatePost(
            @PathVariable UUID postId,
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "page must be greater than or equal to 0") int page,
            @RequestParam(defaultValue = "50")
            @Min(value = 1, message = "size must be greater than or equal to 1")
            @Max(value = MAX_PAGE_SIZE, message = "size must be less than or equal to 100") int size,
            @Valid @RequestBody UpdatePostRequest request,
            @AuthenticationPrincipal GatewayPrincipal principal) {
        PostDetailResponse response = postEditService.updatePost(
                postId, request, UserIdentity.from(principal), page, size);
        return ResponseEntity.ok(threadAuthors.withAuthorNames(response));
    }

    /**
     * Soft deletes a post by marking is_deleted = true.
     *
     * @param postId unique identifier of the post
     * @param principal authenticated user principal
     * @return 204 No Content
     */
    @DeleteMapping("/{postId}")
    @RequirePermission(value = "community.post.write")
    @Operation(summary = "Borrar logicamente una publicacion")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Publicacion eliminada exitosamente"),
            @ApiResponse(responseCode = CODE_401, description = UNAUTHENTICATED_DESC),
            @ApiResponse(responseCode = CODE_403, description = "No autorizado para eliminar la publicacion"),
            @ApiResponse(responseCode = CODE_404, description = NOT_FOUND_DESC),
            @ApiResponse(responseCode = CODE_409, description = "Foro archivado o comunidad de solo lectura")
    })
    public ResponseEntity<Void> deletePost(
            @PathVariable UUID postId,
            @AuthenticationPrincipal GatewayPrincipal principal) {
        postEditService.deletePost(postId, UserIdentity.from(principal));
        return ResponseEntity.noContent().build();
    }

    /**
     * Submits, changes or cancels a vote on a post.
     *
     * @param postId unique identifier of the post
     * @param request vote request payload
     * @param principal authenticated user principal
     * @return updated vote counts and active vote
     */
    @PutMapping("/{postId}/vote")
    @RequirePermission(value = "community.vote.write")
    @Operation(summary = "Votar una publicacion (toggle)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Voto procesado exitosamente"),
            @ApiResponse(responseCode = CODE_401, description = UNAUTHENTICATED_DESC),
            @ApiResponse(responseCode = CODE_403, description = "Acceso denegado a la cohorte"),
            @ApiResponse(responseCode = CODE_404, description = NOT_FOUND_DESC),
            @ApiResponse(responseCode = CODE_409, description = "Publicacion bloqueada, foro archivado o comunidad de solo lectura"),
            @ApiResponse(responseCode = CODE_422, description = "Auto-voto no permitido o valor invalido")
    })
    public ResponseEntity<VoteResponse> votePost(
            @PathVariable final UUID postId,
            @Valid @RequestBody final VoteRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        final VoteResponse response = voteService.votePost(postId, request, UserIdentity.from(principal));
        return ResponseEntity.ok(response);
    }
}
