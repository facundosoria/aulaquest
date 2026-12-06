package ar.edu.utn.frc.tup.p4.community.posts.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.FeedItemResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.FeedPageResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.FeedRequest;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.PostAuthorResponse;
import ar.edu.utn.frc.tup.p4.community.posts.services.FeedService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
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
        FeedControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        FeedController.class
})
class FeedControllerTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID POST_ID = UUID.randomUUID();
    private static final UUID FORUM_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, Set.of("STUDENT"));

    @Autowired
    private FeedService feedService;
    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        FeedService feedService() {
            return mock(FeedService.class);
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
        Mockito.reset(feedService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    private FeedPageResponse samplePageResponse() {
        final FeedItemResponse item = new FeedItemResponse(
                POST_ID, FORUM_ID, "QUESTION", "Feed Title", "OPEN",
                new PostAuthorResponse(USER_ID, "Lucia Perez", null),
                List.of(new TagResponse(UUID.randomUUID(), "java", "java", 1)),
                5, 2, false, true, true, Instant.now(), 1, "Excerpt text", List.of()
        );
        return new FeedPageResponse(List.of(item), 0, 20, 1L, null, null);
    }

    @Test
    @DisplayName("GET /api/community/cohorts/{cohortId}/posts invokes service with defaults (tab=recent, page=0, size=20)")
    void getFeed_defaultParameters_invokesServiceWithDefaults() throws Exception {
        when(feedService.list(eq(COHORT_ID), any(FeedRequest.class), eq(PRINCIPAL)))
                .thenReturn(samplePageResponse());

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/posts", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        final ArgumentCaptor<FeedRequest> captor = ArgumentCaptor.forClass(FeedRequest.class);
        verify(feedService).list(eq(COHORT_ID), captor.capture(), eq(PRINCIPAL));

        final FeedRequest request = captor.getValue();
        org.assertj.core.api.Assertions.assertThat(request.tab()).isEqualTo("recent");
        org.assertj.core.api.Assertions.assertThat(request.page()).isEqualTo(0);
        org.assertj.core.api.Assertions.assertThat(request.size()).isEqualTo(20);
        org.assertj.core.api.Assertions.assertThat(request.authorScope()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"unanswered", "answered", "featured", "popular", "recent", "resolutions"})
    @DisplayName("GET /api/community/cohorts/{cohortId}/posts with tab filter passes tab value")
    void getFeed_withTabFilter_mapsTabEnumCorrectly(final String tab) throws Exception {
        when(feedService.list(eq(COHORT_ID), any(FeedRequest.class), eq(PRINCIPAL)))
                .thenReturn(samplePageResponse());

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/posts", COHORT_ID)
                        .param("tab", tab)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        final ArgumentCaptor<FeedRequest> captor = ArgumentCaptor.forClass(FeedRequest.class);
        verify(feedService).list(eq(COHORT_ID), captor.capture(), eq(PRINCIPAL));
        org.assertj.core.api.Assertions.assertThat(captor.getValue().tab()).isEqualTo(tab);
    }

    @Test
    @DisplayName("GET /api/community/cohorts/{cohortId}/posts with tag filter passes tag")
    void getFeed_withTagFilter_passesNormalizedTag() throws Exception {
        when(feedService.list(eq(COHORT_ID), any(FeedRequest.class), eq(PRINCIPAL)))
                .thenReturn(samplePageResponse());

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/posts", COHORT_ID)
                        .param("tag", "spring-boot")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        final ArgumentCaptor<FeedRequest> captor = ArgumentCaptor.forClass(FeedRequest.class);
        verify(feedService).list(eq(COHORT_ID), captor.capture(), eq(PRINCIPAL));
        org.assertj.core.api.Assertions.assertThat(captor.getValue().tag()).containsExactly("spring-boot");
    }

    @Test
    @DisplayName("GET /api/community/cohorts/{cohortId}/posts with full text query passes search term")
    void getFeed_withFullTextQuery_passesSearchTerm() throws Exception {
        when(feedService.list(eq(COHORT_ID), any(FeedRequest.class), eq(PRINCIPAL)))
                .thenReturn(samplePageResponse());

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/posts", COHORT_ID)
                        .param("q", "docker compose")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        final ArgumentCaptor<FeedRequest> captor = ArgumentCaptor.forClass(FeedRequest.class);
        verify(feedService).list(eq(COHORT_ID), captor.capture(), eq(PRINCIPAL));
        org.assertj.core.api.Assertions.assertThat(captor.getValue().q()).isEqualTo("docker compose");
    }

    @Test
    @DisplayName("GET /api/community/cohorts/{cohortId}/posts with author_scope=students passes students scope")
    void getFeed_withAuthorScope_passesOnlyStudents() throws Exception {
        when(feedService.list(eq(COHORT_ID), any(FeedRequest.class), eq(PRINCIPAL)))
                .thenReturn(samplePageResponse());

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/posts", COHORT_ID)
                        .param("author_scope", "students")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        final ArgumentCaptor<FeedRequest> captor = ArgumentCaptor.forClass(FeedRequest.class);
        verify(feedService).list(eq(COHORT_ID), captor.capture(), eq(PRINCIPAL));
        org.assertj.core.api.Assertions.assertThat(captor.getValue().authorScope()).isEqualTo("students");
    }

    @Test
    @DisplayName("GET /api/community/cohorts/{cohortId}/posts with invalid page or size returns 422")
    void getFeed_withInvalidPageOrNegativeSize_returnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/community/cohorts/{cohortId}/posts", COHORT_ID)
                        .param("page", "-1")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity());

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/posts", COHORT_ID)
                        .param("size", "0")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("GET /api/community/cohorts/{cohortId}/posts serialization uses snake_case contract")
    void getFeed_serialization_usesSnakeCase() throws Exception {
        when(feedService.list(eq(COHORT_ID), any(FeedRequest.class), eq(PRINCIPAL)))
                .thenReturn(samplePageResponse());

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/posts", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].answers_count").value(2))
                .andExpect(jsonPath("$.items[0].post_type").value("QUESTION"))
                .andExpect(jsonPath("$.items[0].has_accepted_answer").value(true))
                .andExpect(jsonPath("$.items[0].is_teacher_validated").value(true))
                .andExpect(jsonPath("$.items[0].my_vote").value(1))
                .andExpect(jsonPath("$.items[0].author.user_id").value(USER_ID.toString()));
    }
}
