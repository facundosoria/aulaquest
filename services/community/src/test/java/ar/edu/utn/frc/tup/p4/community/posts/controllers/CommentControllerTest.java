package ar.edu.utn.frc.tup.p4.community.posts.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateCommentRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAuthorResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostCommentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateCommentRequest;
import ar.edu.utn.frc.tup.p4.community.posts.services.CommentEditService;
import ar.edu.utn.frc.tup.p4.community.posts.services.CommentService;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostThreadAuthorService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@SpringJUnitWebConfig(classes = {
        CommentControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        CommentController.class
})
class CommentControllerTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UUID COMMENT_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, Set.of("STUDENT"));

    @Autowired
    private CommentService commentService;
    @Autowired
    private CommentEditService commentEditService;
    @Autowired
    private PostThreadAuthorService threadAuthors;
    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        CommentService commentService() {
            return mock(CommentService.class);
        }

        @Bean
        CommentEditService commentEditService() {
            return mock(CommentEditService.class);
        }

        @Bean
        PostThreadAuthorService threadAuthors() {
            final PostThreadAuthorService mockService = mock(PostThreadAuthorService.class);
            when(mockService.commentWithAuthorName(any())).thenAnswer(inv -> inv.getArgument(0));
            return mockService;
        }

        @Override
        public void addArgumentResolvers(final List<HandlerMethodArgumentResolver> resolvers) {
            resolvers.add(new HandlerMethodArgumentResolver() {
                @Override
                public boolean supportsParameter(final MethodParameter parameter) {
                    return parameter.hasParameterAnnotation(AuthenticationPrincipal.class);
                }

                @Override
                public Object resolveArgument(final MethodParameter parameter,
                                              final ModelAndViewContainer mavContainer,
                                              final NativeWebRequest webRequest,
                                              final WebDataBinderFactory binderFactory) {
                    return PRINCIPAL;
                }
            });
        }
    }

    @BeforeEach
    void setUp(final WebApplicationContext context) {
        Mockito.reset(commentService, commentEditService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    private PostCommentResponse sampleComment(final UUID pPostId, final UUID pAnswerId) {
        return new PostCommentResponse(
                COMMENT_ID, COHORT_ID, pPostId, pAnswerId, USER_ID,
                new PostAuthorResponse(USER_ID, "Lucia Perez", null),
                "Un comentario valido", false, false, Instant.now(), List.of(), null
        );
    }

    @Test
    @DisplayName("POST /api/community/posts/{postId}/comments returns 201 Created and response DTO")
    void createPostComment_withValidText_returnsCreated() throws Exception {
        final PostCommentResponse response = sampleComment(POST_ID, null);
        when(commentService.commentPost(eq(POST_ID), any(CreateCommentRequest.class), any(GatewayPrincipal.class)))
                .thenReturn(response);

        final String payload = """
                {
                    "content_text": "Un comentario valido"
                }
                """;

        mockMvc.perform(post("/api/community/posts/{postId}/comments", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(COMMENT_ID.toString()))
                .andExpect(jsonPath("$.content_text").value("Un comentario valido"))
                .andExpect(jsonPath("$.author.user_id").value(USER_ID.toString()));

        verify(commentService).commentPost(eq(POST_ID), any(CreateCommentRequest.class), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("POST /api/community/answers/{answerId}/comments returns 201 Created")
    void createAnswerComment_withValidText_returnsCreated() throws Exception {
        final PostCommentResponse response = sampleComment(POST_ID, ANSWER_ID);
        when(commentService.commentAnswer(eq(ANSWER_ID), any(CreateCommentRequest.class), any(GatewayPrincipal.class)))
                .thenReturn(response);

        final String payload = """
                {
                    "content_text": "Un comentario valido"
                }
                """;

        mockMvc.perform(post("/api/community/answers/{answerId}/comments", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(COMMENT_ID.toString()))
                .andExpect(jsonPath("$.answer_id").value(ANSWER_ID.toString()))
                .andExpect(jsonPath("$.content_text").value("Un comentario valido"));

        verify(commentService).commentAnswer(eq(ANSWER_ID), any(CreateCommentRequest.class), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("POST /api/community/posts/{postId}/comments with blank text returns 422")
    void createComment_withBlankText_returnsBadRequest() throws Exception {
        final String payload = """
                {
                    "content_text": "   "
                }
                """;

        mockMvc.perform(post("/api/community/posts/{postId}/comments", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'content_text')]").exists());
    }

    @Test
    @DisplayName("POST /api/community/posts/{postId}/comments with excessive length returns 422")
    void createComment_withExcessiveLength_returnsBadRequest() throws Exception {
        final String excessive = "a".repeat(1001);
        final String payload = String.format("""
                {
                    "content_text": "%s"
                }
                """, excessive);

        mockMvc.perform(post("/api/community/posts/{postId}/comments", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'content_text')]").exists());
    }

    @Test
    @DisplayName("DELETE /api/community/comments/{commentId} as author returns 204 No Content")
    void deleteComment_asAuthor_returnsNoContent() throws Exception {
        mockMvc.perform(delete("/api/community/comments/{commentId}", COMMENT_ID))
                .andExpect(status().isNoContent());

        verify(commentEditService).delete(eq(COMMENT_ID), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("DELETE /api/community/comments/{commentId} by unauthorized user returns 403 Forbidden")
    void deleteComment_asUnauthorizedUser_returnsForbidden() throws Exception {
        doThrow(CommunityException.accessDenied("Solo el autor puede borrar su comentario"))
                .when(commentEditService).delete(eq(COMMENT_ID), any());

        mockMvc.perform(delete("/api/community/comments/{commentId}", COMMENT_ID))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("PATCH /api/community/comments/{commentId} with valid text returns 200 OK and updated comment")
    void editComment_withValidText_returnsOk() throws Exception {
        final PostCommentResponse edited = new PostCommentResponse(
                COMMENT_ID, COHORT_ID, POST_ID, null, USER_ID,
                new PostAuthorResponse(USER_ID, "Lucia Perez", null),
                "Texto editado del comentario", false, false, Instant.now(), List.of(), null
        );
        when(commentEditService.edit(eq(COMMENT_ID), any(UpdateCommentRequest.class), any(GatewayPrincipal.class)))
                .thenReturn(edited);

        final String payload = """
                {
                    "content_text": "Texto editado del comentario"
                }
                """;

        mockMvc.perform(patch("/api/community/comments/{commentId}", COMMENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(COMMENT_ID.toString()))
                .andExpect(jsonPath("$.content_text").value("Texto editado del comentario"));

        verify(commentEditService).edit(eq(COMMENT_ID), any(UpdateCommentRequest.class), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("PATCH /api/community/comments/{commentId} with blank text returns 422")
    void editComment_withBlankText_returnsUnprocessableEntity() throws Exception {
        final String payload = """
                {
                    "content_text": "   "
                }
                """;

        mockMvc.perform(patch("/api/community/comments/{commentId}", COMMENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'content_text')]").exists());
    }

    @Test
    @DisplayName("PATCH /api/community/comments/{commentId} by unauthorized user returns 403 Forbidden")
    void editComment_asUnauthorizedUser_returnsForbidden() throws Exception {
        doThrow(CommunityException.accessDenied("Solo el autor puede editar su comentario"))
                .when(commentEditService).edit(eq(COMMENT_ID), any(UpdateCommentRequest.class), any());

        final String payload = """
                {
                    "content_text": "Texto editado"
                }
                """;

        mockMvc.perform(patch("/api/community/comments/{commentId}", COMMENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("PATCH /api/community/comments/{commentId} when comment not found returns 404 Not Found")
    void editComment_whenCommentNotFound_returnsNotFound() throws Exception {
        doThrow(CommunityException.notFound("Comentario no encontrado"))
                .when(commentEditService).edit(eq(COMMENT_ID), any(UpdateCommentRequest.class), any());

        final String payload = """
                {
                    "content_text": "Texto editado"
                }
                """;

        mockMvc.perform(patch("/api/community/comments/{commentId}", COMMENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @DisplayName("PATCH /api/community/comments/{commentId} when window expired or post locked returns 409 Conflict")
    void editComment_whenWindowExpiredOrLocked_returnsConflict() throws Exception {
        doThrow(CommunityException.conflict("Ventana de edicion expirada o post bloqueado"))
                .when(commentEditService).edit(eq(COMMENT_ID), any(UpdateCommentRequest.class), any());

        final String payload = """
                {
                    "content_text": "Texto editado"
                }
                """;

        mockMvc.perform(patch("/api/community/comments/{commentId}", COMMENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    @DisplayName("POST comments: omitted content_format means MARKDOWN and the response carries it")
    void createComment_withoutFormat_defaultsToMarkdown() throws Exception {
        final PostCommentResponse created = new PostCommentResponse(
                COMMENT_ID, COHORT_ID, POST_ID, null, USER_ID,
                new PostAuthorResponse(USER_ID, "Lucia Perez", null),
                "Un **comentario**", false, false, Instant.now(), List.of(), null, "MARKDOWN");
        when(commentService.commentPost(eq(POST_ID), any(CreateCommentRequest.class), any(GatewayPrincipal.class)))
                .thenReturn(created);

        mockMvc.perform(post("/api/community/posts/{postId}/comments", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"Un **comentario**\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content_text").value("Un **comentario**"))
                .andExpect(jsonPath("$.content_format").value("MARKDOWN"));

        final org.mockito.ArgumentCaptor<CreateCommentRequest> sent =
                org.mockito.ArgumentCaptor.forClass(CreateCommentRequest.class);
        verify(commentService).commentPost(eq(POST_ID), sent.capture(), eq(PRINCIPAL));
        org.assertj.core.api.Assertions.assertThat(sent.getValue().contentFormat()).isEqualTo("MARKDOWN");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"HTML", "TEXT", "markdown", ""})
    @DisplayName("POST comments: only MARKDOWN is accepted, anything else returns 422 validation-failed")
    void createComment_withOtherFormat_returnsUnprocessable(final String format) throws Exception {
        mockMvc.perform(post("/api/community/posts/{postId}/comments", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"hola\",\"content_format\":\"" + format + "\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'content_format')]").exists());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"HTML", "TEXT"})
    @DisplayName("PATCH comments: only MARKDOWN is accepted, anything else returns 422 validation-failed")
    void editComment_withOtherFormat_returnsUnprocessable(final String format) throws Exception {
        mockMvc.perform(patch("/api/community/comments/{commentId}", COMMENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_text\":\"hola\",\"content_format\":\"" + format + "\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'content_format')]").exists());
    }
}
