package ar.edu.utn.frc.tup.p4.community.posts.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAnswerResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAuthorResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostDetailResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.ThreadAnswerResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.VoteResponse;
import ar.edu.utn.frc.tup.p4.community.posts.services.AnswerService;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostService;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostThreadAuthorService;
import ar.edu.utn.frc.tup.p4.community.posts.services.VoteService;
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
        AnswerControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        AnswerController.class
})
class AnswerControllerTest {

    @Autowired
    private AnswerService answerService;
    @Autowired
    private VoteService voteService;
    @Autowired
    private PostService postService;
    @Autowired
    private PostThreadAuthorService postThreadAuthorService;
    private MockMvc mockMvc;

    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, Set.of("STUDENT"));

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        AnswerService answerService() {
            return mock(AnswerService.class);
        }

        @Bean
        VoteService voteService() {
            return mock(VoteService.class);
        }

        @Bean
        PostService postService() {
            return mock(PostService.class);
        }

        @Bean
        PostThreadAuthorService postThreadAuthorService() {
            PostThreadAuthorService mockService = mock(PostThreadAuthorService.class);
            when(mockService.withAuthorNames(any())).thenAnswer(inv -> inv.getArgument(0));
            when(mockService.withAuthorName(any())).thenAnswer(inv -> ThreadAnswerResponse.of(inv.getArgument(0)));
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
        Mockito.reset(answerService, voteService, postService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    private PostAnswerResponse buildAnswerResponse() {
        Instant now = Instant.now();
        return new PostAnswerResponse(
                ANSWER_ID, POST_ID, USER_ID, "Updated markdown text", 0, 0, 0, 0,
                false, false, false, false, now, now, List.of(), null
        );
    }

    @Test
    @DisplayName("PATCH /api/community/answers/{answerId} responde 200 OK al actualizar contenido")
    void updateAnswerReturns200() throws Exception {
        PostAnswerResponse response = buildAnswerResponse();
        when(answerService.updateAnswer(eq(ANSWER_ID), any(), any())).thenReturn(response);

        mockMvc.perform(patch("/api/community/answers/{answerId}", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Updated markdown text\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ANSWER_ID.toString()))
                .andExpect(jsonPath("$.content_markdown").value("Updated markdown text"));
    }

    @Test
    @DisplayName("PATCH /api/community/answers/{answerId} responde 403 Forbidden cuando usuario no tiene permisos")
    void updateAnswerReturns403() throws Exception {
        when(answerService.updateAnswer(eq(ANSWER_ID), any(), any()))
                .thenThrow(CommunityException.accessDenied("No tienes permisos para modificar el contenido"));

        mockMvc.perform(patch("/api/community/answers/{answerId}", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Updated markdown text\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("PATCH /api/community/answers/{answerId} responde 404 Not Found cuando la respuesta no existe")
    void updateAnswerReturns404() throws Exception {
        when(answerService.updateAnswer(eq(ANSWER_ID), any(), any()))
                .thenThrow(CommunityException.notFound("Respuesta no encontrada"));

        mockMvc.perform(patch("/api/community/answers/{answerId}", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Updated markdown text\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("PATCH /api/community/answers/{answerId} responde 409 Conflict cuando el post esta bloqueado")
    void updateAnswerReturns409() throws Exception {
        when(answerService.updateAnswer(eq(ANSWER_ID), any(), any()))
                .thenThrow(CommunityException.conflict("La publicacion esta bloqueada"));

        mockMvc.perform(patch("/api/community/answers/{answerId}", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Updated markdown text\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("PATCH /api/community/answers/{answerId} responde 422 cuando content_markdown es blanco")
    void updateAnswerBlankReturns422() throws Exception {
        mockMvc.perform(patch("/api/community/answers/{answerId}", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"   \"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("DELETE /api/community/answers/{answerId} responde 204 No Content al eliminar")
    void deleteAnswerReturns204() throws Exception {
        mockMvc.perform(delete("/api/community/answers/{answerId}", ANSWER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("DELETE /api/community/answers/{answerId} responde 403 Forbidden cuando usuario no tiene permisos")
    void deleteAnswerReturns403() throws Exception {
        doThrow(CommunityException.accessDenied("No tienes permisos para eliminar esta respuesta"))
                .when(answerService).deleteAnswer(eq(ANSWER_ID), any());

        mockMvc.perform(delete("/api/community/answers/{answerId}", ANSWER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("PUT /api/community/answers/{answerId}/vote responde 200 OK con conteos actualizados")
    void voteAnswerReturns200() throws Exception {
        VoteResponse response = new VoteResponse(1, 1, 0, 1);
        when(voteService.voteAnswer(eq(ANSWER_ID), any(), any())).thenReturn(response);

        mockMvc.perform(put("/api/community/answers/{answerId}/vote", ANSWER_ID)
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
    @DisplayName("PUT /api/community/answers/{answerId}/vote responde 422 cuando el valor es invalido")
    void voteAnswerInvalidValueReturns422() throws Exception {
        mockMvc.perform(put("/api/community/answers/{answerId}/vote", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":0}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("PUT /api/community/answers/{answerId}/vote responde 422 cuando es auto-voto")
    void voteAnswerSelfVoteReturns422() throws Exception {
        when(voteService.voteAnswer(eq(ANSWER_ID), any(), any()))
                .thenThrow(CommunityException.selfVote("No puedes votar tu propia respuesta"));

        mockMvc.perform(put("/api/community/answers/{answerId}/vote", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/self-vote"));
    }

    @Test
    @DisplayName("PUT /api/community/answers/{answerId}/vote responde 409 cuando la publicacion esta bloqueada")
    void voteAnswerConflictReturns409() throws Exception {
        when(voteService.voteAnswer(eq(ANSWER_ID), any(), any()))
                .thenThrow(CommunityException.conflict("La publicacion esta bloqueada"));

        mockMvc.perform(put("/api/community/answers/{answerId}/vote", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("PUT /api/community/answers/{answerId}/vote responde 403 cuando no tiene acceso a la cohorte")
    void voteAnswerForbiddenReturns403() throws Exception {
        when(voteService.voteAnswer(eq(ANSWER_ID), any(), any()))
                .thenThrow(CommunityException.accessDenied("Acceso denegado a la cohorte"));

        mockMvc.perform(put("/api/community/answers/{answerId}/vote", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("PUT /api/community/answers/{answerId}/vote responde 404 cuando la respuesta no existe")
    void voteAnswerNotFoundReturns404() throws Exception {
        when(voteService.voteAnswer(eq(ANSWER_ID), any(), any()))
                .thenThrow(CommunityException.notFound("Respuesta no encontrada"));

        mockMvc.perform(put("/api/community/answers/{answerId}/vote", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    private PostDetailResponse buildPostDetailResponse() {
        final Instant now = Instant.now();
        final PostAnswerResponse answer = new PostAnswerResponse(
                ANSWER_ID, POST_ID, USER_ID, "Answer markdown", 5, 5, 0, 0,
                true, false, false, false, now, now, List.of(), null
        );
        return new PostDetailResponse(
                POST_ID, UUID.randomUUID(), UUID.randomUUID(), USER_ID, new PostAuthorResponse(USER_ID),
                "QUESTION", null,
                "Question Title", "Question content", "OPEN", null, null,
                5, 5, 0, 0, 1, 10, false, false, false, now, now,
                List.of(), List.of(), List.of(), List.of(ThreadAnswerResponse.of(answer)),
                0, 50, 1, 1, List.of(), null, false
        );
    }

    @Test
    @DisplayName("POST /api/community/answers/{answerId}/accept responde 200 OK con el hilo actualizado")
    void acceptAnswerReturns200() throws Exception {
        final PostDetailResponse detail = buildPostDetailResponse();
        when(answerService.acceptAnswer(eq(ANSWER_ID), any())).thenReturn(POST_ID);
        when(postService.getPostThread(eq(POST_ID), eq(0), eq(50), any(), eq(false))).thenReturn(detail);

        mockMvc.perform(post("/api/community/answers/{answerId}/accept", ANSWER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(POST_ID.toString()))
                .andExpect(jsonPath("$.answers[0].id").value(ANSWER_ID.toString()))
                .andExpect(jsonPath("$.answers[0].is_accepted").value(true));
    }

    @Test
    @DisplayName("POST /api/community/answers/{answerId}/accept con page y size devuelve la pagina solicitada")
    void acceptAnswerWithPaginationReturns200() throws Exception {
        final PostDetailResponse detail = buildPostDetailResponse();
        when(answerService.acceptAnswer(eq(ANSWER_ID), any())).thenReturn(POST_ID);
        when(postService.getPostThread(eq(POST_ID), eq(2), eq(25), any(), eq(false))).thenReturn(detail);

        mockMvc.perform(post("/api/community/answers/{answerId}/accept", ANSWER_ID)
                        .param("page", "2")
                        .param("size", "25")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(POST_ID.toString()));
    }

    @Test
    @DisplayName("POST /api/community/answers/{answerId}/accept responde 403 cuando no es el autor")
    void acceptAnswerForbiddenReturns403() throws Exception {
        when(answerService.acceptAnswer(eq(ANSWER_ID), any()))
                .thenThrow(CommunityException.accessDenied("Solo el autor de la pregunta puede aceptar una respuesta"));

        mockMvc.perform(post("/api/community/answers/{answerId}/accept", ANSWER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("POST /api/community/answers/{answerId}/accept responde 404 cuando la respuesta no existe")
    void acceptAnswerNotFoundReturns404() throws Exception {
        when(answerService.acceptAnswer(eq(ANSWER_ID), any()))
                .thenThrow(CommunityException.notFound("Respuesta no encontrada"));

        mockMvc.perform(post("/api/community/answers/{answerId}/accept", ANSWER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("POST /api/community/answers/{answerId}/accept responde 409 cuando la publicacion esta bloqueada")
    void acceptAnswerConflictReturns409() throws Exception {
        when(answerService.acceptAnswer(eq(ANSWER_ID), any()))
                .thenThrow(CommunityException.conflict("La publicacion se encuentra bloqueada"));

        mockMvc.perform(post("/api/community/answers/{answerId}/accept", ANSWER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("POST /api/community/answers/{answerId}/accept responde 422 cuando el autor intenta auto-aceptarse")
    void acceptAnswerSelfAcceptanceReturns422() throws Exception {
        when(answerService.acceptAnswer(eq(ANSWER_ID), any()))
                .thenThrow(CommunityException.selfAcceptance("No es posible aceptar una respuesta propia"));

        mockMvc.perform(post("/api/community/answers/{answerId}/accept", ANSWER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/self-acceptance"))
                .andExpect(jsonPath("$.code").value("COMMUNITY_SELF_ACCEPTANCE"));
    }

    @Test
    @DisplayName("PATCH answers: content_format HTML reaches the service and the response carries it")
    void updateAnswerWithHtmlFormatIsForwarded() throws Exception {
        final Instant now = Instant.now();
        when(answerService.updateAnswer(eq(ANSWER_ID), any(), any())).thenReturn(new PostAnswerResponse(
                ANSWER_ID, POST_ID, USER_ID, "<p>Hola</p>", 0, 0, 0, 0,
                false, false, false, false, now, now, List.of(), List.of(), null, "HTML"));

        mockMvc.perform(patch("/api/community/answers/{answerId}", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"<p>Hola</p>\",\"content_format\":\"HTML\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_format").value("HTML"));

        final org.mockito.ArgumentCaptor<ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateAnswerRequest> sent =
                org.mockito.ArgumentCaptor.forClass(
                        ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateAnswerRequest.class);
        org.mockito.Mockito.verify(answerService).updateAnswer(eq(ANSWER_ID), sent.capture(), any());
        org.assertj.core.api.Assertions.assertThat(sent.getValue().contentFormat()).isEqualTo("HTML");
    }

    @Test
    @DisplayName("PATCH answers: omitted content_format stays null so the stored format is kept")
    void updateAnswerWithoutFormatKeepsTheStoredOne() throws Exception {
        when(answerService.updateAnswer(eq(ANSWER_ID), any(), any())).thenReturn(buildAnswerResponse());

        mockMvc.perform(patch("/api/community/answers/{answerId}", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"Updated markdown text\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content_format").value("MARKDOWN"));

        final org.mockito.ArgumentCaptor<ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateAnswerRequest> sent =
                org.mockito.ArgumentCaptor.forClass(
                        ar.edu.utn.frc.tup.p4.community.posts.dtos.UpdateAnswerRequest.class);
        org.mockito.Mockito.verify(answerService).updateAnswer(eq(ANSWER_ID), sent.capture(), any());
        org.assertj.core.api.Assertions.assertThat(sent.getValue().contentFormat()).isNull();
    }

    @Test
    @DisplayName("PATCH answers: a content_format outside MARKDOWN|HTML returns 422 validation-failed")
    void updateAnswerWithUnknownFormatReturns422() throws Exception {
        mockMvc.perform(patch("/api/community/answers/{answerId}", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_markdown\":\"x\",\"content_format\":\"TEXT\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'content_format')]").exists());
    }
}
