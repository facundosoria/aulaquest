package ar.edu.utn.frc.tup.p4.community.moderation.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ContentModerationService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
        ContentModerationControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        ContentModerationController.class
})
class ContentModerationControllerTest {

    @Autowired
    private ContentModerationService contentModerationService;

    private MockMvc mockMvc;

    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UUID COMMENT_ID = UUID.randomUUID();
    private static final UUID REPORT_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL =
            GatewayPrincipal.person(UUID.randomUUID(), Set.of("STUDENT"));

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        ContentModerationService contentModerationService() {
            return mock(ContentModerationService.class);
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
        reset(contentModerationService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    private ModerationActionResponse response(final String targetType, final UUID targetId,
                                              final String action, final boolean hidden) {
        return new ModerationActionResponse(targetType, targetId, action, hidden,
                hidden ? REPORT_ID : null, hidden ? "RESOLVED" : null);
    }

    @Test
    @DisplayName("POST /posts/{postId}/moderation responde 200 con la publicacion oculta")
    void moderatePostReturns200() throws Exception {
        when(contentModerationService.moderate(eq(ReportTargetType.POST), eq(POST_ID), any(), any()))
                .thenReturn(response("POST", POST_ID, "HIDE", true));

        mockMvc.perform(post("/api/community/posts/{postId}/moderation", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"HIDE\",\"reason\":\"spam\",\"report_id\":\"" + REPORT_ID + "\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("POST"))
                .andExpect(jsonPath("$.target_id").value(POST_ID.toString()))
                .andExpect(jsonPath("$.action").value("HIDE"))
                .andExpect(jsonPath("$.hidden").value(true))
                .andExpect(jsonPath("$.report_id").value(REPORT_ID.toString()))
                .andExpect(jsonPath("$.report_status").value("RESOLVED"));

        verify(contentModerationService).moderate(eq(ReportTargetType.POST), eq(POST_ID),
                any(ModerationActionRequest.class), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("POST /posts/{postId}/moderation acepta action FEATURE y llega al servicio")
    void moderatePostFeatureActionAccepted() throws Exception {
        when(contentModerationService.moderate(eq(ReportTargetType.POST), eq(POST_ID), any(), any()))
                .thenReturn(new ModerationActionResponse("POST", POST_ID, "FEATURE", false, null, null));

        mockMvc.perform(post("/api/community/posts/{postId}/moderation", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"FEATURE\",\"reason\":\"Destacada\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("POST"))
                .andExpect(jsonPath("$.target_id").value(POST_ID.toString()))
                .andExpect(jsonPath("$.action").value("FEATURE"))
                .andExpect(jsonPath("$.hidden").value(false));

        verify(contentModerationService).moderate(eq(ReportTargetType.POST), eq(POST_ID),
                any(ModerationActionRequest.class), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("POST /answers/{answerId}/moderation responde 200 con la respuesta visible")
    void moderateAnswerReturns200() throws Exception {
        when(contentModerationService.moderate(eq(ReportTargetType.ANSWER), eq(ANSWER_ID), any(), any()))
                .thenReturn(response("ANSWER", ANSWER_ID, "RESTORE", false));

        mockMvc.perform(post("/api/community/answers/{answerId}/moderation", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"RESTORE\",\"reason\":\"era una broma\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("ANSWER"))
                .andExpect(jsonPath("$.action").value("RESTORE"))
                .andExpect(jsonPath("$.hidden").value(false))
                .andExpect(jsonPath("$.report_id").doesNotExist())
                .andExpect(jsonPath("$.report_status").doesNotExist());
    }

    @Test
    @DisplayName("POST /comments/{commentId}/moderation responde 200 con el comentario oculto")
    void moderateCommentReturns200() throws Exception {
        when(contentModerationService.moderate(eq(ReportTargetType.COMMENT), eq(COMMENT_ID), any(), any()))
                .thenReturn(response("COMMENT", COMMENT_ID, "HIDE", true));

        mockMvc.perform(post("/api/community/comments/{commentId}/moderation", COMMENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"HIDE\",\"reason\":\"ofensivo\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("COMMENT"))
                .andExpect(jsonPath("$.hidden").value(true));
    }

    @Test
    @DisplayName("POST de una accion reversible sin reason llega al servicio")
    void reversibleActionWithoutReasonReachesTheService() throws Exception {
        mockMvc.perform(post("/api/community/posts/{postId}/moderation", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"REOPEN\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("POST de una sancion sin reason responde 422 validation-failed en el campo reason")
    void moderateWithoutReasonReturns422() throws Exception {
        mockMvc.perform(post("/api/community/posts/{postId}/moderation", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"HIDE\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
    }

    @Test
    @DisplayName("POST moderacion sin action responde 422 validation-failed")
    void moderateWithoutActionReturns422() throws Exception {
        mockMvc.perform(post("/api/community/posts/{postId}/moderation", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"spam\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[0].field").value("action"));
    }

    @Test
    @DisplayName("POST moderacion con action DUPLICATE y canonical_post_id llega al servicio")
    void moderateDuplicateReachesService() throws Exception {
        final UUID canonicalId = UUID.randomUUID();
        when(contentModerationService.moderate(eq(ReportTargetType.POST), eq(POST_ID), any(), any()))
                .thenReturn(response("POST", POST_ID, "DUPLICATE", false));

        mockMvc.perform(post("/api/community/posts/{postId}/moderation", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"DUPLICATE\",\"reason\":\"ya preguntado\","
                                + "\"canonical_post_id\":\"" + canonicalId + "\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action").value("DUPLICATE"));

        verify(contentModerationService).moderate(eq(ReportTargetType.POST), eq(POST_ID),
                argThat(request -> "DUPLICATE".equals(request.action().name())), any());
    }

    @Test
    @DisplayName("POST moderacion con action desconocida responde 400 bad-request")
    void moderateWithUnknownActionReturns400() throws Exception {
        mockMvc.perform(post("/api/community/posts/{postId}/moderation", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"ARCHIVE\",\"reason\":\"spam\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/bad-request"));
    }

    @Test
    @DisplayName("Un conflicto de estado se traduce en 409")
    void conflictIsMappedTo409() throws Exception {
        when(contentModerationService.moderate(any(), any(), any(), any()))
                .thenThrow(CommunityException.conflict("La publicacion ya esta oculta"));

        mockMvc.perform(post("/api/community/posts/{postId}/moderation", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"HIDE\",\"reason\":\"spam\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("Un rol sin permiso se traduce en 403")
    void accessDeniedIsMappedTo403() throws Exception {
        when(contentModerationService.moderate(any(), any(), any(), any()))
                .thenThrow(CommunityException.accessDenied("No tienes permiso para ocultar contenido"));

        mockMvc.perform(post("/api/community/comments/{commentId}/moderation", COMMENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"HIDE\",\"reason\":\"spam\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    @DisplayName("Un contenido inexistente se traduce en 404")
    void notFoundIsMappedTo404() throws Exception {
        when(contentModerationService.moderate(any(), any(), any(), any()))
                .thenThrow(CommunityException.notFound("Respuesta no encontrada"));

        mockMvc.perform(post("/api/community/answers/{answerId}/moderation", ANSWER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"HIDE\",\"reason\":\"spam\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/not-found"));
    }

    @Test
    @DisplayName("Una comunidad de solo lectura se traduce en 409")
    void readOnlyCommunityIsMappedTo409() throws Exception {
        when(contentModerationService.moderate(any(), any(), any(), any()))
                .thenThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"));

        mockMvc.perform(post("/api/community/posts/{postId}/moderation", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"RESTORE\",\"reason\":\"correccion\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/community-read-only"));
    }

    @Test
    @DisplayName("Un postId mal formado responde 400 bad-request")
    void malformedPostIdReturns400() throws Exception {
        mockMvc.perform(post("/api/community/posts/{postId}/moderation", "not-a-uuid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"HIDE\",\"reason\":\"spam\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/bad-request"));
    }
}
