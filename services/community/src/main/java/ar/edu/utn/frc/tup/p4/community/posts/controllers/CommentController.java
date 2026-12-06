package ar.edu.utn.frc.tup.p4.community.posts.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateCommentRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostCommentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateCommentRequest;
import ar.edu.utn.frc.tup.p4.community.posts.services.CommentEditService;
import ar.edu.utn.frc.tup.p4.community.posts.services.CommentService;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostThreadAuthorService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints to comment, and to edit or delete own comments.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}")
@Tag(name = "Comments", description = "Comentarios sobre preguntas y respuestas")
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public class CommentController {

    /** Comment domain service. */
    private final CommentService commentService;

    /** Comment edition service. */
    private final CommentEditService commentEditService;

    /** Author name resolver. */
    private final PostThreadAuthorService threadAuthors;

    /**
     * Constructs the controller.
     *
     * @param pCommentService comment domain service
     * @param pCommentEditService comment edition service
     * @param pThreadAuthors author name resolver
     */
    public CommentController(final CommentService pCommentService,
                             final CommentEditService pCommentEditService,
                             final PostThreadAuthorService pThreadAuthors) {
        this.commentService = pCommentService;
        this.commentEditService = pCommentEditService;
        this.threadAuthors = pThreadAuthors;
    }

    /**
     * Comments a question.
     *
     * @param postId commented post
     * @param request comment payload
     * @param principal authenticated caller
     * @return the created comment
     */
    @PostMapping("/posts/{postId}/comments")
    @RequirePermission(value = "community.comment.write")
    @Operation(summary = "Comentar una pregunta")
    public ResponseEntity<PostCommentResponse> commentPost(
            @PathVariable final UUID postId,
            @Valid @RequestBody final CreateCommentRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        final PostCommentResponse created = commentService.commentPost(postId, request, principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(threadAuthors.commentWithAuthorName(created));
    }

    /**
     * Comments an answer.
     *
     * @param answerId commented answer
     * @param request comment payload
     * @param principal authenticated caller
     * @return the created comment
     */
    @PostMapping("/answers/{answerId}/comments")
    @RequirePermission(value = "community.comment.write")
    @Operation(summary = "Comentar una respuesta")
    public ResponseEntity<PostCommentResponse> commentAnswer(
            @PathVariable final UUID answerId,
            @Valid @RequestBody final CreateCommentRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        final PostCommentResponse created = commentService.commentAnswer(answerId, request, principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(threadAuthors.commentWithAuthorName(created));
    }

    /**
     * Edits the text of the caller's own comment.
     *
     * @param commentId comment to edit
     * @param request new text
     * @param principal authenticated caller
     * @return the edited comment
     */
    @PatchMapping("/comments/{commentId}")
    @RequirePermission(value = "community.comment.write")
    @Operation(summary = "Editar el comentario propio")
    public ResponseEntity<PostCommentResponse> editComment(
            @PathVariable final UUID commentId,
            @Valid @RequestBody final UpdateCommentRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        final PostCommentResponse edited = commentEditService.edit(commentId, request, principal);
        return ResponseEntity.ok(threadAuthors.commentWithAuthorName(edited));
    }

    /**
     * Soft deletes the caller's own comment.
     *
     * @param commentId comment to delete
     * @param principal authenticated caller
     * @return 204 No Content
     */
    @DeleteMapping("/comments/{commentId}")
    @RequirePermission(value = "community.comment.write")
    @Operation(summary = "Borrar logicamente el comentario propio")
    public ResponseEntity<Void> deleteComment(
            @PathVariable final UUID commentId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        commentEditService.delete(commentId, principal);
        return ResponseEntity.noContent().build();
    }
}
