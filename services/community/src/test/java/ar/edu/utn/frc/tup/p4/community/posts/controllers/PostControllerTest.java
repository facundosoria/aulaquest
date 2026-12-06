package ar.edu.utn.frc.tup.p4.community.posts.controllers;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAnswerResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAttachmentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAuthorResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostCommentResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostDetailResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.ThreadAnswerResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.VoteResponse;
import ar.edu.utn.frc.tup.p4.community.posts.services.AnswerService;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostEditService;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostService;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostThreadAuthorService;
import ar.edu.utn.frc.tup.p4.community.posts.services.VoteService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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
        PostControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        PostController.class
})
class PostControllerTest {

    @Autowired
    private PostService postService;
    @Autowired
    private AnswerService answerService;
    @Autowired
    private PostEditService postEditService;
    @Autowired
    private VoteService voteService;
    @Autowired
    private PostThreadAuthorService threadAuthors;
    private MockMvc mockMvc;

    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID FORUM_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final String AVATAR = "https://garage.test/avatars/ana?sig=1";
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, Set.of("STUDENT"));

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        PostService postService() {
            return mock(PostService.class);
        }

        @Bean
        AnswerService answerService() {
            return mock(AnswerService.class);
        }

        @Bean
        PostEditService postEditService() {
            return mock(PostEditService.class);
        }

        @Bean
        VoteService voteService() {
            return mock(VoteService.class);
        }

        @Bean
        PostThreadAuthorService postThreadAuthorService() {
            return mock(PostThreadAuthorService.class);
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
        Mockito.reset(postService, answerService, postEditService, voteService, threadAuthors);
        when(threadAuthors.withAuthorNames(any())).thenAnswer(call -> call.getArgument(0));
        when(threadAuthors.withAuthorName(any())).thenAnswer(call -> ThreadAnswerResponse.of(call.getArgument(0)));
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    private PostDetailResponse buildMockResponse() {
        Instant now = Instant.now();
        UUID ansId = UUID.randomUUID();

        PostCommentResponse comment = new PostCommentResponse(
                UUID.randomUUID(), COHORT_ID, POST_ID, ansId, USER_ID, new PostAuthorResponse(USER_ID),
                "Child comment text", false, false, now, null
        );
        PostCommentResponse postComment = new PostCommentResponse(
                UUID.randomUUID(), COHORT_ID, POST_ID, null, USER_ID, new PostAuthorResponse(USER_ID),
                "Post comment text", false, false, now, null
        );

        PostAnswerResponse answer = new PostAnswerResponse(
                ansId, POST_ID, USER_ID, "Answer markdown", 5, 5, 0, 0,
                true, false, false, false, now, now, List.of(comment), null
        );

        TagResponse tag = new TagResponse(UUID.randomUUID(), "Spring", "spring", 1);
        PostAttachmentResponse attachment = new PostAttachmentResponse(
                UUID.randomUUID(), POST_ID, "code.zip", 2048L, "application/zip", USER_ID, now, null
        );

        return new PostDetailResponse(
                POST_ID, COHORT_ID, FORUM_ID, USER_ID, new PostAuthorResponse(USER_ID), "QUESTION", null,
                "Post Title", "Question content", "OPEN", null, null,
                10, 10, 0, 0, 1, 101, false, false, false, now, now,
                List.of(tag), List.of(attachment), List.of(postComment), List.of(ThreadAnswerResponse.of(answer)),
                0, 50, 1, 1, List.of(), null, false
        );
    }

    @Test
    @DisplayName("GET /api/community/posts/{postId} responde 200 OK con el hilo completo")
    void getPostThreadReturns200() throws Exception {
        PostDetailResponse response = buildMockResponse();
        when(postService.getPostThread(eq(POST_ID), eq(0), eq(50), any())).thenReturn(response);

        mockMvc.perform(get("/api/community/posts/{postId}", POST_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(POST_ID.toString()))
                .andExpect(jsonPath("$.title").value("Post Title"))
                .andExpect(jsonPath("$.views_count").value(101))
                .andExpect(jsonPath("$.tags[0].name").value("Spring"))
                .andExpect(jsonPath("$.attachments[0].filename").value("code.zip"))
                .andExpect(jsonPath("$.attachments[0].preview_url").value(nullValue()))
                .andExpect(jsonPath("$.answers[0].is_accepted").value(true))
                .andExpect(jsonPath("$.answers[0].comments[0].content_text").value("Child comment text"))
                .andExpect(jsonPath("$.total_answers").value(1))
                .andExpect(jsonPath("$.total_pages").value(1));
    }

    @Test
    @DisplayName("GET /api/community/posts/{postId} agrega author.display_name a post, respuestas y comentarios")
    void getPostThreadAddsAuthorNamesWithoutRemovingAuthorUserId() throws Exception {
        PostDetailResponse response = buildMockResponse();
        when(postService.getPostThread(eq(POST_ID), eq(0), eq(50), any())).thenReturn(response);
        when(threadAuthors.withAuthorNames(response))
                .thenReturn(response.withAuthorNames(Map.of(USER_ID, new PostAuthorResponse(USER_ID, "Ana López", AVATAR))));

        mockMvc.perform(get("/api/community/posts/{postId}", POST_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.author_user_id").value(USER_ID.toString()))
                .andExpect(jsonPath("$.author.user_id").value(USER_ID.toString()))
                .andExpect(jsonPath("$.author.display_name").value("Ana López"))
                .andExpect(jsonPath("$.author.avatar_url").value(AVATAR))
                .andExpect(jsonPath("$.comments[0].author_user_id").value(USER_ID.toString()))
                .andExpect(jsonPath("$.comments[0].author.display_name").value("Ana López"))
                .andExpect(jsonPath("$.answers[0].id").isString())
                .andExpect(jsonPath("$.answers[0].answer").doesNotExist())
                .andExpect(jsonPath("$.answers[0].author_user_id").value(USER_ID.toString()))
                .andExpect(jsonPath("$.answers[0].author.user_id").value(USER_ID.toString()))
                .andExpect(jsonPath("$.answers[0].author.display_name").value("Ana López"))
                .andExpect(jsonPath("$.answers[0].comments[0].author.display_name").value("Ana López"))
                .andExpect(jsonPath("$.answers[0].comments[0].author.avatar_url").value(AVATAR));
    }

    @Test
    @DisplayName("GET /api/community/posts/{postId} con paginacion personalizada envia page y size")
    void getPostThreadWithPagination() throws Exception {
        PostDetailResponse response = buildMockResponse();
        when(postService.getPostThread(eq(POST_ID), eq(2), eq(10), any())).thenReturn(response);

        mockMvc.perform(get("/api/community/posts/{postId}", POST_ID)
                        .param("page", "2")
                        .param("size", "10")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET /api/community/posts/{postId} responde 404 ProblemDetail cuando no existe o no es visible")
    void getPostThreadReturns404() throws Exception {
        when(postService.getPostThread(eq(POST_ID), eq(0), eq(50), any()))
                .thenThrow(CommunityException.notFound("Publicacion no encontrada o no visible"));

        mockMvc.perform(get("/api/community/posts/{postId}", POST_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"))
                .andExpect(jsonPath("$.title").value("Not found"))
                .andExpect(jsonPath("$.detail").value("Resource not found"));
    }

    @Test
    @DisplayName("GET /api/community/posts/{postId} con UUID invalido responde 400 Bad Request ProblemDetail")
    void getPostThreadWithMalformedUuidReturns400() throws Exception {
        mockMvc.perform(get("/api/community/posts/{postId}", "no-uuid")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/bad-request"));
    }

    @Test
    @DisplayName("GET /api/community/posts/{postId} con page negativo responde 422 validation-failed")
    void getPostThreadWithNegativePageReturns422() throws Exception {
        mockMvc.perform(get("/api/community/posts/{postId}", POST_ID)
                        .param("page", "-1")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("page"));
    }

    @Test
    @DisplayName("GET /api/community/posts/{postId} con size cero responde 422 validation-failed")
    void getPostThreadWithZeroSizeReturns422() throws Exception {
        mockMvc.perform(get("/api/community/posts/{postId}", POST_ID)
                        .param("size", "0")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }

    @Test
    @DisplayName("GET /api/community/posts/{postId} con size mayor a 100 responde 422 validation-failed")
    void getPostThreadWithSizeGreaterThanMaxReturns422() throws Exception {
        mockMvc.perform(get("/api/community/posts/{postId}", POST_ID)
                        .param("size", "101")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("size"));
    }

    @Test
    @DisplayName("POST /api/community/posts/{postId}/answers responde 201 Created con respuesta creada")
    void createAnswerSuccessfullyReturns201() throws Exception {
        UUID answerId = UUID.randomUUID();
        Instant now = Instant.now();
        PostAnswerResponse response = new PostAnswerResponse(
                answerId, POST_ID, USER_ID,
                "Debes verificar que el objeto no sea nulo antes de invocarlo.",
                0, 0, 0, 0, false, false, false, false, now, now, List.of(), null
        );
        when(answerService.createAnswer(eq(POST_ID), any(), any())).thenReturn(response);

        mockMvc.perform(post("/api/community/posts/{postId}/answers", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Debes verificar que el objeto no sea nulo antes de invocarlo.\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(answerId.toString()))
                .andExpect(jsonPath("$.post_id").value(POST_ID.toString()))
                .andExpect(jsonPath("$.author_user_id").value(USER_ID.toString()))
                .andExpect(jsonPath("$.content_markdown").value("Debes verificar que el objeto no sea nulo antes de invocarlo."))
                .andExpect(jsonPath("$.is_accepted").value(false))
                .andExpect(jsonPath("$.author.user_id").value(USER_ID.toString()));
    }

    @Test
    @DisplayName("POST /api/community/posts/{postId}/answers con contenido en blanco responde 422 validation-failed")
    void createAnswerWithBlankContentReturns422() throws Exception {
        mockMvc.perform(post("/api/community/posts/{postId}/answers", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"   \"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("content_markdown"));
    }

    @Test
    @DisplayName("POST /api/community/posts/{postId}/answers con contenido mayor a 30000 responde 422 validation-failed")
    void createAnswerWithTooLongContentReturns422() throws Exception {
        String longContent = "a".repeat(30001);
        mockMvc.perform(post("/api/community/posts/{postId}/answers", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"" + longContent + "\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("content_markdown"));
    }

    @Test
    @DisplayName("POST /api/community/posts/{postId}/answers con UUID invalido responde 400 Bad Request")
    void createAnswerWithMalformedUuidReturns400() throws Exception {
        mockMvc.perform(post("/api/community/posts/{postId}/answers", "not-a-uuid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Respuesta valida\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/bad-request"));
    }

    @Test
    @DisplayName("POST /api/community/posts/{postId}/answers cuando post no existe responde 404 not-found")
    void createAnswerWhenPostNotFoundReturns404() throws Exception {
        when(answerService.createAnswer(eq(POST_ID), any(), any()))
                .thenThrow(CommunityException.notFound("Post no encontrado"));

        mockMvc.perform(post("/api/community/posts/{postId}/answers", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Respuesta valida\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("POST /api/community/posts/{postId}/answers cuando post esta cerrado responde 409 conflict")
    void createAnswerWhenPostClosedReturns409() throws Exception {
        when(answerService.createAnswer(eq(POST_ID), any(), any()))
                .thenThrow(CommunityException.conflict("No se puede responder"));

        mockMvc.perform(post("/api/community/posts/{postId}/answers", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Respuesta valida\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("POST /api/community/posts/{postId}/answers cuando comunidad es read-only responde 409 community-read-only")
    void createAnswerWhenCommunityReadOnlyReturns409() throws Exception {
        when(answerService.createAnswer(eq(POST_ID), any(), any()))
                .thenThrow(CommunityException.communityReadOnly("Comunidad en solo lectura"));

        mockMvc.perform(post("/api/community/posts/{postId}/answers", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Respuesta valida\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));
    }

    @Test
    @DisplayName("POST /api/community/posts/{postId}/answers cuando usuario no tiene acceso responde 403 access-denied")
    void createAnswerWhenAccessDeniedReturns403() throws Exception {
        when(answerService.createAnswer(eq(POST_ID), any(), any()))
                .thenThrow(CommunityException.accessDenied("Usuario no pertenece a la cohorte"));

        mockMvc.perform(post("/api/community/posts/{postId}/answers", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Respuesta valida\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("PATCH /api/community/posts/{postId} responde 200 OK cuando la edicion es exitosa")
    void updatePostReturns200() throws Exception {
        PostDetailResponse detail = buildMockResponse();
        when(postEditService.updatePost(eq(POST_ID), any(), any(), eq(0), eq(50))).thenReturn(detail);

        mockMvc.perform(patch("/api/community/posts/{postId}", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Updated Title\",\"tags\":[\"spring\",\"java\"],\"content_markdown\":\"New text\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(POST_ID.toString()));
        verify(threadAuthors).withAuthorNames(detail);
    }

    @Test
    @DisplayName("PATCH /api/community/posts/{postId} acepta lista vacia de tags y retorna 200")
    void updatePostWithEmptyTagsReturns200() throws Exception {
        PostDetailResponse detail = buildMockResponse();
        when(postEditService.updatePost(eq(POST_ID), any(), any(), eq(0), eq(50))).thenReturn(detail);

        mockMvc.perform(patch("/api/community/posts/{postId}", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tags\":[]}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(POST_ID.toString()));
    }

    @Test
    @DisplayName("PATCH /api/community/posts/{postId} con mas de 5 tags responde 422")
    void updatePostWithMoreThanFiveTagsReturns422() throws Exception {
        mockMvc.perform(patch("/api/community/posts/{postId}", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tags\":[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\"]}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
    }

    @Test
    @DisplayName("PATCH /api/community/posts/{postId} respeta parametros page y size de respuestas")
    void updatePostWithCustomPageAndSize() throws Exception {
        PostDetailResponse detail = buildMockResponse();
        when(postEditService.updatePost(eq(POST_ID), any(), any(), eq(2), eq(10))).thenReturn(detail);

        mockMvc.perform(patch("/api/community/posts/{postId}?page=2&size=10", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"New text\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(POST_ID.toString()));
        verify(postEditService).updatePost(eq(POST_ID), any(), any(), eq(2), eq(10));
    }

    @Test
    @DisplayName("PATCH /api/community/posts/{postId} responde 422 Unprocessable Entity cuando el titulo es menor a 10 caracteres")
    void updatePostReturns422WhenTitleTooShort() throws Exception {
        mockMvc.perform(patch("/api/community/posts/{postId}", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Corto\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("PATCH /api/community/posts/{postId} responde 422 Unprocessable Entity cuando el titulo solo contiene espacios")
    void updatePostReturns422WhenTitleBlank() throws Exception {
        mockMvc.perform(patch("/api/community/posts/{postId}", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"            \"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("PATCH /api/community/posts/{postId} responde 422 Unprocessable Entity cuando el titulo contiene un caracter NUL")
    void updatePostReturns422WhenTitleContainsNul() throws Exception {
        mockMvc.perform(patch("/api/community/posts/{postId}", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Titulo valido \\u0000 con nulo\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].field").value("title"));
    }

    @Test
    @DisplayName("PATCH /api/community/posts/{postId} responde 403 Forbidden cuando usuario no tiene permisos")
    void updatePostReturns403() throws Exception {
        when(postEditService.updatePost(eq(POST_ID), any(), any(), anyInt(), anyInt()))
                .thenThrow(CommunityException.accessDenied("No tienes permisos para modificar el contenido"));

        mockMvc.perform(patch("/api/community/posts/{postId}", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"New text\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("PATCH /api/community/posts/{postId} responde 404 Not Found cuando el post no existe")
    void updatePostReturns404() throws Exception {
        when(postEditService.updatePost(eq(POST_ID), any(), any(), anyInt(), anyInt()))
                .thenThrow(CommunityException.notFound("Publicacion no encontrada"));

        mockMvc.perform(patch("/api/community/posts/{postId}", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Updated Title Longer\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("DELETE /api/community/posts/{postId} responde 204 No Content cuando el borrado es exitoso")
    void deletePostReturns204() throws Exception {
        mockMvc.perform(delete("/api/community/posts/{postId}", POST_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("DELETE /api/community/posts/{postId} responde 403 Forbidden cuando no tiene permisos")
    void deletePostReturns403() throws Exception {
        doThrow(CommunityException.accessDenied("No tienes permisos para eliminar esta publicacion"))
                .when(postEditService).deletePost(eq(POST_ID), any());

        mockMvc.perform(delete("/api/community/posts/{postId}", POST_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("PUT /api/community/posts/{postId}/vote responde 200 OK con conteos actualizados")
    void votePostReturns200() throws Exception {
        VoteResponse response = new VoteResponse(1, 1, 0, 1);
        when(voteService.votePost(eq(POST_ID), any(), any())).thenReturn(response);

        mockMvc.perform(put("/api/community/posts/{postId}/vote", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(1))
                .andExpect(jsonPath("$.upvotes_count").value(1))
                .andExpect(jsonPath("$.downvotes_count").value(0))
                .andExpect(jsonPath("$.my_vote").value(1));
    }

    @Test
    @DisplayName("PUT /api/community/posts/{postId}/vote responde 422 cuando el valor es invalido")
    void votePostInvalidValueReturns422() throws Exception {
        mockMvc.perform(put("/api/community/posts/{postId}/vote", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":0}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("PUT /api/community/posts/{postId}/vote responde 422 cuando es auto-voto")
    void votePostSelfVoteReturns422() throws Exception {
        when(voteService.votePost(eq(POST_ID), any(), any()))
                .thenThrow(CommunityException.selfVote("No puedes votar tu propia publicacion"));

        mockMvc.perform(put("/api/community/posts/{postId}/vote", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/self-vote"));
    }

    @Test
    @DisplayName("PUT /api/community/posts/{postId}/vote responde 409 cuando el post esta bloqueado")
    void votePostLockedReturns409() throws Exception {
        when(voteService.votePost(eq(POST_ID), any(), any()))
                .thenThrow(CommunityException.conflict("La publicacion esta bloqueada"));

        mockMvc.perform(put("/api/community/posts/{postId}/vote", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("PUT /api/community/posts/{postId}/vote responde 403 cuando no tiene acceso a la cohorte")
    void votePostForbiddenReturns403() throws Exception {
        when(voteService.votePost(eq(POST_ID), any(), any()))
                .thenThrow(CommunityException.accessDenied("Acceso denegado a la cohorte"));

        mockMvc.perform(put("/api/community/posts/{postId}/vote", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("PUT /api/community/posts/{postId}/vote responde 404 cuando la publicacion no existe")
    void votePostNotFoundReturns404() throws Exception {
        when(voteService.votePost(eq(POST_ID), any(), any()))
                .thenThrow(CommunityException.notFound("Publicacion no encontrada"));

        mockMvc.perform(put("/api/community/posts/{postId}/vote", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("POST answers: omitted content_format reaches the service as MARKDOWN, HTML is accepted")
    void createAnswerFormatIsForwarded() throws Exception {
        final Instant now = Instant.now();
        when(answerService.createAnswer(eq(POST_ID), any(), any())).thenReturn(new PostAnswerResponse(
                UUID.randomUUID(), POST_ID, UUID.randomUUID(), "<p>Hola</p>", 0, 0, 0, 0,
                false, false, false, false, now, now, List.of(), List.of(), null, "HTML"));

        mockMvc.perform(post("/api/community/posts/{postId}/answers", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"<p>Hola</p>\",\"content_format\":\"HTML\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content_format").value("HTML"));

        mockMvc.perform(post("/api/community/posts/{postId}/answers", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"hola\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated());

        final org.mockito.ArgumentCaptor<ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateAnswerRequest> sent =
                org.mockito.ArgumentCaptor.forClass(
                        ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateAnswerRequest.class);
        org.mockito.Mockito.verify(answerService, org.mockito.Mockito.times(2))
                .createAnswer(eq(POST_ID), sent.capture(), any());
        org.assertj.core.api.Assertions.assertThat(sent.getAllValues())
                .extracting(ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateAnswerRequest::contentFormat)
                .containsExactly("HTML", "MARKDOWN");
    }

    @Test
    @DisplayName("POST answers: a content_format outside MARKDOWN|HTML returns 422 validation-failed")
    void createAnswerWithUnknownFormatReturns422() throws Exception {
        mockMvc.perform(post("/api/community/posts/{postId}/answers", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"hola\",\"content_format\":\"TEXT\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'content_format')]").exists());
    }

    @Test
    @DisplayName("PATCH posts: a content_format outside MARKDOWN|HTML returns 422 validation-failed")
    void updatePostWithUnknownFormatReturns422() throws Exception {
        mockMvc.perform(patch("/api/community/posts/{postId}", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"hola\",\"content_format\":\"TEXT\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
    }
}
