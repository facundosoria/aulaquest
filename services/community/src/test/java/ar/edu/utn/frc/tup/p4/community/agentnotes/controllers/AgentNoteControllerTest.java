package ar.edu.utn.frc.tup.p4.community.agentnotes.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.agentnotes.dtos.AgentNoteAuthorResponse;
import ar.edu.utn.frc.tup.p4.community.agentnotes.dtos.AgentNoteListResponse;
import ar.edu.utn.frc.tup.p4.community.agentnotes.dtos.AgentNoteResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAction;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ContentModerationService;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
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

/**
 * Web slice tests for {@link AgentNoteController} validating parameter binding and RFC 9457 error mapping.
 *
 * <p>Note: Real role authorization and filter security are exercised in the corresponding
 * EndpointIT integration tests; in this slice, @AuthenticationPrincipal is stubbed and 403
 * scenarios verify domain exception translation into ProblemDetail.
 */
@SpringJUnitWebConfig(classes = {
        AgentNoteControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        AgentNoteController.class
})
class AgentNoteControllerTest {

    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID NOTE_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL =
            GatewayPrincipal.person(USER_ID, Set.of("PROFESSOR"));

    @Autowired
    private PostService postService;

    @Autowired
    private ContentModerationService contentModerationService;

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        PostService postService() {
            return mock(PostService.class);
        }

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
        reset(postService, contentModerationService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        objectMapper = new ObjectMapper();
    }

    @Test
    @DisplayName("GET /api/community/posts/{postId}/agent-notes returns 200 with list of notes")
    void listAgentNotesReturnsOk() throws Exception {
        final AgentNoteAuthorResponse author = new AgentNoteAuthorResponse("TPI Agent", "https://s3.local/bot.png");
        final AgentNoteResponse note = new AgentNoteResponse(
                NOTE_ID, "POST", POST_ID, null, null,
                "READY", "Explicacion generada por IA", List.of(),
                author, false, false, Instant.parse("2026-10-31T05:00:00Z")
        );
        final AgentNoteListResponse response = new AgentNoteListResponse(List.of(note));

        when(postService.getAgentNotes(eq(POST_ID), any())).thenReturn(response);

        mockMvc.perform(get("/api/community/posts/{postId}/agent-notes", POST_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(NOTE_ID.toString()))
                .andExpect(jsonPath("$.items[0].trigger_type").value("POST"))
                .andExpect(jsonPath("$.items[0].status").value("READY"))
                .andExpect(jsonPath("$.items[0].content_markdown").value("Explicacion generada por IA"))
                .andExpect(jsonPath("$.items[0].agent.display_name").value("TPI Agent"))
                .andExpect(jsonPath("$.items[0].is_hidden").value(false));

        verify(postService).getAgentNotes(eq(POST_ID), any());
    }

    @Test
    @DisplayName("GET /api/community/posts/{postId}/agent-notes returns 404 when post is missing")
    void listAgentNotesReturns404WhenPostMissing() throws Exception {
        when(postService.getAgentNotes(eq(POST_ID), any()))
                .thenThrow(CommunityException.notFound("Publicacion no encontrada"));

        mockMvc.perform(get("/api/community/posts/{postId}/agent-notes", POST_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not found"));
    }

    @Test
    @DisplayName("POST /api/community/agent-notes/{noteId}/moderation hides note successfully")
    void moderateAgentNoteHidesSuccessfully() throws Exception {
        final ModerationActionRequest request = new ModerationActionRequest(
                ModerationAction.HIDE, "Nota irrelevante o desactualizada", null, null
        );
        final ModerationActionResponse response = new ModerationActionResponse(
                "AGENT_NOTE", NOTE_ID, "HIDE", true, null, null
        );

        when(contentModerationService.moderate(eq(ReportTargetType.AGENT_NOTE), eq(NOTE_ID), any(), eq(PRINCIPAL)))
                .thenReturn(response);

        mockMvc.perform(post("/api/community/agent-notes/{noteId}/moderation", NOTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.target_type").value("AGENT_NOTE"))
                .andExpect(jsonPath("$.target_id").value(NOTE_ID.toString()))
                .andExpect(jsonPath("$.action").value("HIDE"))
                .andExpect(jsonPath("$.hidden").value(true));

        verify(contentModerationService).moderate(
                eq(ReportTargetType.AGENT_NOTE), eq(NOTE_ID),
                argThat(req -> ModerationAction.HIDE.equals(req.action())
                        && "Nota irrelevante o desactualizada".equals(req.reason())),
                eq(PRINCIPAL)
        );
    }

    @Test
    @DisplayName("POST /api/community/agent-notes/{noteId}/moderation restores note without requiring reason")
    void moderateAgentNoteRestoresWithoutReason() throws Exception {
        final ModerationActionRequest request = new ModerationActionRequest(
                ModerationAction.RESTORE, null, null, null
        );
        final ModerationActionResponse response = new ModerationActionResponse(
                "AGENT_NOTE", NOTE_ID, "RESTORE", false, null, null
        );

        when(contentModerationService.moderate(eq(ReportTargetType.AGENT_NOTE), eq(NOTE_ID), any(), eq(PRINCIPAL)))
                .thenReturn(response);

        mockMvc.perform(post("/api/community/agent-notes/{noteId}/moderation", NOTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(false));
    }

    @Test
    @DisplayName("POST /api/community/agent-notes/{noteId}/moderation returns 403 when forbidden")
    void moderateAgentNoteReturns403WhenForbidden() throws Exception {
        final ModerationActionRequest request = new ModerationActionRequest(
                ModerationAction.HIDE, "Spam", null, null
        );

        when(contentModerationService.moderate(eq(ReportTargetType.AGENT_NOTE), eq(NOTE_ID), any(), eq(PRINCIPAL)))
                .thenThrow(CommunityException.accessDenied("Sin permisos de moderacion"));

        mockMvc.perform(post("/api/community/agent-notes/{noteId}/moderation", NOTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("Access denied"));
    }

    @Test
    @DisplayName("POST /api/community/agent-notes/{noteId}/moderation returns 404 when note is missing")
    void moderateAgentNoteReturns404WhenNoteMissing() throws Exception {
        final ModerationActionRequest request = new ModerationActionRequest(
                ModerationAction.HIDE, "No valida", null, null
        );

        when(contentModerationService.moderate(eq(ReportTargetType.AGENT_NOTE), eq(NOTE_ID), any(), eq(PRINCIPAL)))
                .thenThrow(CommunityException.notFound("Nota no encontrada"));

        mockMvc.perform(post("/api/community/agent-notes/{noteId}/moderation", NOTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not found"));
    }

    @Test
    @DisplayName("POST /api/community/agent-notes/{noteId}/moderation returns 422 when action requires reason but reason is blank")
    void moderateAgentNoteReturns422WhenReasonMissingOnSanction() throws Exception {
        final ModerationActionRequest request = new ModerationActionRequest(
                ModerationAction.HIDE, "   ", null, null
        );

        mockMvc.perform(post("/api/community/agent-notes/{noteId}/moderation", NOTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
    }

    @Test
    @DisplayName("POST /api/community/agent-notes/{noteId}/moderation returns 422 when action is null")
    void moderateAgentNoteReturns422WhenActionIsNull() throws Exception {
        final ModerationActionRequest request = new ModerationActionRequest(
                null, "Alguna razon", null, null
        );

        mockMvc.perform(post("/api/community/agent-notes/{noteId}/moderation", NOTE_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.errors[0].field").value("action"));
    }
}
