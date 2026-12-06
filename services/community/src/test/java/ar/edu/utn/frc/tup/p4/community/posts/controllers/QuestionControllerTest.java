package ar.edu.utn.frc.tup.p4.community.posts.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.CreateQuestionRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.QuestionResponse;
import ar.edu.utn.frc.tup.p4.community.posts.services.QuestionService;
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
        QuestionControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        QuestionController.class
})
class QuestionControllerTest {

    private static final UUID FORUM_ID = UUID.randomUUID();
    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, Set.of("STUDENT"));

    @Autowired
    private QuestionService questionService;
    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        QuestionService questionService() {
            return mock(QuestionService.class);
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
        Mockito.reset(questionService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    private QuestionResponse buildQuestionResponse() {
        return new QuestionResponse(
                POST_ID, FORUM_ID, COHORT_ID, USER_ID, "QUESTION", null,
                "Valid Title Question", "Valid Markdown Content", "OPEN",
                List.of(new TagResponse(UUID.randomUUID(), "java", "java", 1)),
                0, 0, Instant.now()
        );
    }

    @Test
    @DisplayName("POST /api/community/forums/{forumId}/posts returns 201 Created with QuestionResponse")
    void createQuestion_withValidPayload_returnsCreated() throws Exception {
        final QuestionResponse response = buildQuestionResponse();
        when(questionService.create(eq(FORUM_ID), any(CreateQuestionRequest.class), any(GatewayPrincipal.class)))
                .thenReturn(response);

        final String payload = """
                {
                    "title": "Valid Title Question",
                    "content_markdown": "Valid Markdown Content",
                    "post_type": "QUESTION",
                    "tags": ["java"]
                }
                """;

        mockMvc.perform(post("/api/community/forums/{forumId}/posts", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(POST_ID.toString()))
                .andExpect(jsonPath("$.title").value("Valid Title Question"))
                .andExpect(jsonPath("$.post_type").value("QUESTION"))
                .andExpect(jsonPath("$.status").value("OPEN"));

        verify(questionService).create(eq(FORUM_ID), any(CreateQuestionRequest.class), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("POST /api/community/forums/{forumId}/posts with blank title returns 422 Unprocessable Content Problem Details")
    void createQuestion_withBlankTitle_returnsUnprocessableEntityProblemDetails() throws Exception {
        final String payload = """
                {
                    "title": "          ",
                    "content_markdown": "Valid Markdown Content",
                    "post_type": "QUESTION",
                    "tags": ["java"]
                }
                """;

        mockMvc.perform(post("/api/community/forums/{forumId}/posts", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'title')]").exists());
    }

    @Test
    @DisplayName("POST /api/community/forums/{forumId}/posts with title exceeding 255 chars returns 422")
    void createQuestion_withExceededTitleLength_returnsUnprocessableEntity() throws Exception {
        final String longTitle = "a".repeat(256);
        final String payload = String.format("""
                {
                    "title": "%s",
                    "content_markdown": "Valid Markdown Content",
                    "post_type": "QUESTION",
                    "tags": ["java"]
                }
                """, longTitle);

        mockMvc.perform(post("/api/community/forums/{forumId}/posts", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'title')]").exists());
    }

    @Test
    @DisplayName("POST /api/community/forums/{forumId}/posts with blank content returns 422")
    void createQuestion_withBlankContent_returnsUnprocessableEntity() throws Exception {
        final String payload = """
                {
                    "title": "Valid Title Question",
                    "content_markdown": "   ",
                    "post_type": "QUESTION",
                    "tags": ["java"]
                }
                """;

        mockMvc.perform(post("/api/community/forums/{forumId}/posts", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'content_markdown')]").exists());
    }

    @Test
    @DisplayName("POST /api/community/forums/{forumId}/posts with more than 5 tags returns 422")
    void createQuestion_withExceededTagsCount_returnsUnprocessableEntity() throws Exception {
        final String payload = """
                {
                    "title": "Valid Title Question",
                    "content_markdown": "Valid Markdown Content",
                    "post_type": "QUESTION",
                    "tags": ["t1", "t2", "t3", "t4", "t5", "t6"]
                }
                """;

        mockMvc.perform(post("/api/community/forums/{forumId}/posts", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'tags')]").exists());
    }

    @Test
    @DisplayName("POST /api/community/forums/{forumId}/posts with empty tags returns 201 Created")
    void createQuestion_withEmptyTags_returnsCreated() throws Exception {
        final QuestionResponse response = buildQuestionResponse();
        when(questionService.create(eq(FORUM_ID), any(CreateQuestionRequest.class), any(GatewayPrincipal.class)))
                .thenReturn(response);

        final String payload = """
                {
                    "title": "Valid Title Question",
                    "content_markdown": "Valid Markdown Content",
                    "post_type": "QUESTION",
                    "tags": []
                }
                """;

        mockMvc.perform(post("/api/community/forums/{forumId}/posts", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(POST_ID.toString()));
    }

    @Test
    @DisplayName("POST /api/community/forums/{forumId}/posts with null tags returns 201 Created")
    void createQuestion_withNullTags_returnsCreated() throws Exception {
        final QuestionResponse response = buildQuestionResponse();
        when(questionService.create(eq(FORUM_ID), any(CreateQuestionRequest.class), any(GatewayPrincipal.class)))
                .thenReturn(response);

        final String payload = """
                {
                    "title": "Valid Title Question",
                    "content_markdown": "Valid Markdown Content",
                    "post_type": "QUESTION",
                    "tags": null
                }
                """;

        mockMvc.perform(post("/api/community/forums/{forumId}/posts", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(POST_ID.toString()));
    }

    @Test
    @DisplayName("POST /api/community/forums/{forumId}/posts without tags returns 201 Created")
    void createQuestion_withoutTags_returnsCreated() throws Exception {
        final QuestionResponse response = buildQuestionResponse();
        when(questionService.create(eq(FORUM_ID), any(CreateQuestionRequest.class), any(GatewayPrincipal.class)))
                .thenReturn(response);

        final String payload = """
                {
                    "title": "Valid Title Question",
                    "content_markdown": "Valid Markdown Content",
                    "post_type": "QUESTION"
                }
                """;

        mockMvc.perform(post("/api/community/forums/{forumId}/posts", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(POST_ID.toString()));
    }

    @Test
    @DisplayName("POST /api/community/forums/{forumId}/posts when forum archived returns 409 Conflict")
    void createQuestion_whenForumArchived_returnsConflict() throws Exception {
        when(questionService.create(eq(FORUM_ID), any(CreateQuestionRequest.class), any(GatewayPrincipal.class)))
                .thenThrow(CommunityException.forumArchived());

        final String payload = """
                {
                    "title": "Valid Title Question",
                    "content_markdown": "Valid Markdown Content",
                    "post_type": "QUESTION",
                    "tags": ["java"]
                }
                """;

        mockMvc.perform(post("/api/community/forums/{forumId}/posts", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/forum-archived"))
                .andExpect(jsonPath("$.code").value("COMMUNITY_FORUM_ARCHIVED"));
    }

    @Test
    @DisplayName("POST posts: content_format HTML reaches the service and the response carries it")
    void createQuestion_withHtmlFormat_isForwarded() throws Exception {
        final QuestionResponse html = new QuestionResponse(
                POST_ID, FORUM_ID, COHORT_ID, USER_ID, "QUESTION", null,
                "Valid Title Question", "<p>Hola</p>", "OPEN", List.of(), 0, 0, Instant.now(), "HTML");
        when(questionService.create(eq(FORUM_ID), any(CreateQuestionRequest.class), any(GatewayPrincipal.class)))
                .thenReturn(html);

        mockMvc.perform(post("/api/community/forums/{forumId}/posts", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Valid Title Question\",\"content_markdown\":\"<p>Hola</p>\","
                                + "\"post_type\":\"QUESTION\",\"content_format\":\"HTML\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content_markdown").value("<p>Hola</p>"))
                .andExpect(jsonPath("$.content_format").value("HTML"));

        final org.mockito.ArgumentCaptor<CreateQuestionRequest> sent =
                org.mockito.ArgumentCaptor.forClass(CreateQuestionRequest.class);
        verify(questionService).create(eq(FORUM_ID), sent.capture(), eq(PRINCIPAL));
        org.assertj.core.api.Assertions.assertThat(sent.getValue().contentFormat()).isEqualTo("HTML");
    }

    @Test
    @DisplayName("POST posts: omitted content_format means MARKDOWN")
    void createQuestion_withoutFormat_defaultsToMarkdown() throws Exception {
        when(questionService.create(eq(FORUM_ID), any(CreateQuestionRequest.class), any(GatewayPrincipal.class)))
                .thenReturn(buildQuestionResponse());

        mockMvc.perform(post("/api/community/forums/{forumId}/posts", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Valid Title Question\",\"content_markdown\":\"x\","
                                + "\"post_type\":\"QUESTION\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content_format").value("MARKDOWN"));

        final org.mockito.ArgumentCaptor<CreateQuestionRequest> sent =
                org.mockito.ArgumentCaptor.forClass(CreateQuestionRequest.class);
        verify(questionService).create(eq(FORUM_ID), sent.capture(), eq(PRINCIPAL));
        org.assertj.core.api.Assertions.assertThat(sent.getValue().contentFormat()).isEqualTo("MARKDOWN");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"TEXT", "html", "RTF", ""})
    @DisplayName("POST posts: a content_format outside MARKDOWN|HTML returns 422 validation-failed")
    void createQuestion_withUnknownFormat_returnsUnprocessable(final String format) throws Exception {
        mockMvc.perform(post("/api/community/forums/{forumId}/posts", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Valid Title Question\",\"content_markdown\":\"x\","
                                + "\"post_type\":\"QUESTION\",\"content_format\":\"" + format + "\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'content_format')]").exists());
    }
}
