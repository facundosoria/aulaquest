package ar.edu.utn.frc.tup.p4.community.posts.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.posts.dtos.TeacherValidationResponse;
import ar.edu.utn.frc.tup.p4.community.posts.services.TeacherValidationService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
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
        TeacherValidationControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        TeacherValidationController.class
})
class TeacherValidationControllerTest {

    private static final UUID ANSWER_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, Set.of("TEACHER"));

    @Autowired
    private TeacherValidationService teacherValidationService;
    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        TeacherValidationService teacherValidationService() {
            return mock(TeacherValidationService.class);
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
        Mockito.reset(teacherValidationService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    @DisplayName("POST /api/community/answers/{answerId}/validation by professor returns 200 OK with is_teacher_validated=true")
    void validateAnswer_byProfessor_returnsOkWithUpdatedAnswer() throws Exception {
        final TeacherValidationResponse response = new TeacherValidationResponse("ANSWER", ANSWER_ID, true);
        when(teacherValidationService.applyAnswerValidation(eq(ANSWER_ID), eq(true), eq(PRINCIPAL)))
                .thenReturn(response);

        mockMvc.perform(post("/api/community/answers/{answerId}/validation", ANSWER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("ANSWER"))
                .andExpect(jsonPath("$.target_id").value(ANSWER_ID.toString()))
                .andExpect(jsonPath("$.is_teacher_validated").value(true));

        verify(teacherValidationService).applyAnswerValidation(eq(ANSWER_ID), eq(true), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("POST /api/community/answers/{answerId}/validation by student returns 403 Forbidden")
    void validateAnswer_byStudent_returnsForbidden() throws Exception {
        when(teacherValidationService.applyAnswerValidation(eq(ANSWER_ID), eq(true), any()))
                .thenThrow(CommunityException.accessDenied("Rol sin permiso para validar oficialmente"));

        mockMvc.perform(post("/api/community/answers/{answerId}/validation", ANSWER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("DELETE /api/community/answers/{answerId}/validation by professor unvalidates and returns 200 OK")
    void invalidateAnswer_byProfessor_returnsOk() throws Exception {
        final TeacherValidationResponse response = new TeacherValidationResponse("ANSWER", ANSWER_ID, false);
        when(teacherValidationService.applyAnswerValidation(eq(ANSWER_ID), eq(false), eq(PRINCIPAL)))
                .thenReturn(response);

        mockMvc.perform(delete("/api/community/answers/{answerId}/validation", ANSWER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("ANSWER"))
                .andExpect(jsonPath("$.target_id").value(ANSWER_ID.toString()))
                .andExpect(jsonPath("$.is_teacher_validated").value(false));

        verify(teacherValidationService).applyAnswerValidation(eq(ANSWER_ID), eq(false), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("POST /api/community/answers/{answerId}/validation on deleted answer returns 404 Not Found")
    void validateAnswer_onDeletedAnswer_returnsNotFound() throws Exception {
        when(teacherValidationService.applyAnswerValidation(eq(ANSWER_ID), eq(true), any()))
                .thenThrow(CommunityException.notFound("Respuesta no encontrada"));

        mockMvc.perform(post("/api/community/answers/{answerId}/validation", ANSWER_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @DisplayName("POST /api/community/posts/{postId}/validation when community is read-only returns 409 Conflict")
    void validatePost_whenCommunityReadOnly_returnsConflict() throws Exception {
        when(teacherValidationService.applyPostValidation(eq(POST_ID), eq(true), any()))
                .thenThrow(CommunityException.communityReadOnly("La comunidad es de solo lectura"));

        mockMvc.perform(post("/api/community/posts/{postId}/validation", POST_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COMMUNITY_READ_ONLY"));
    }

    @Test
    @DisplayName("POST /api/community/posts/{postId}/validation by professor validates post and returns 200 OK")
    void validatePost_byProfessor_returnsOkWithUpdatedPost() throws Exception {
        final TeacherValidationResponse response = new TeacherValidationResponse("POST", POST_ID, true);
        when(teacherValidationService.applyPostValidation(eq(POST_ID), eq(true), eq(PRINCIPAL)))
                .thenReturn(response);

        mockMvc.perform(post("/api/community/posts/{postId}/validation", POST_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("POST"))
                .andExpect(jsonPath("$.target_id").value(POST_ID.toString()))
                .andExpect(jsonPath("$.is_teacher_validated").value(true));

        verify(teacherValidationService).applyPostValidation(eq(POST_ID), eq(true), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("DELETE /api/community/posts/{postId}/validation by professor unvalidates post and returns 200 OK")
    void unvalidatePost_byProfessor_returnsOk() throws Exception {
        final TeacherValidationResponse response = new TeacherValidationResponse("POST", POST_ID, false);
        when(teacherValidationService.applyPostValidation(eq(POST_ID), eq(false), eq(PRINCIPAL)))
                .thenReturn(response);

        mockMvc.perform(delete("/api/community/posts/{postId}/validation", POST_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("POST"))
                .andExpect(jsonPath("$.target_id").value(POST_ID.toString()))
                .andExpect(jsonPath("$.is_teacher_validated").value(false));

        verify(teacherValidationService).applyPostValidation(eq(POST_ID), eq(false), eq(PRINCIPAL));
    }
}
