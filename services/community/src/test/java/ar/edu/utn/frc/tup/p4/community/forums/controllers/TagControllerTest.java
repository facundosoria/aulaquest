package ar.edu.utn.frc.tup.p4.community.forums.controllers;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.forums.dtos.TagResponse;
import ar.edu.utn.frc.tup.p4.community.forums.services.TagService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.util.Collections;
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
        TagControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        TagController.class
})
class TagControllerTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID TAG_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, Set.of("STUDENT"));

    @Autowired
    private TagService tagService;
    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        TagService tagService() {
            return mock(TagService.class);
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
        Mockito.reset(tagService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    @DisplayName("GET /api/community/cohorts/{cohortId}/tags without prefix calls service with null query")
    void listTags_withoutPrefix_callsServiceWithNullPrefix() throws Exception {
        when(tagService.suggest(eq(COHORT_ID), eq(null), eq(PRINCIPAL)))
                .thenReturn(List.of(new TagResponse(TAG_ID, "java", "java", 5)));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/tags", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        verify(tagService).suggest(eq(COHORT_ID), eq(null), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("GET /api/community/cohorts/{cohortId}/tags?q=jav calls service with normalized query")
    void listTags_withPrefix_callsServiceWithQuery() throws Exception {
        when(tagService.suggest(eq(COHORT_ID), eq("jav"), eq(PRINCIPAL)))
                .thenReturn(List.of(new TagResponse(TAG_ID, "java", "java", 5)));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/tags", COHORT_ID)
                        .param("q", "jav")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        verify(tagService).suggest(eq(COHORT_ID), eq("jav"), eq(PRINCIPAL));
    }

    @Test
    @DisplayName("GET /api/community/cohorts/{cohortId}/tags returns 200 OK with empty array [] when no tags found")
    void listTags_emptyResults_returnsEmptyArray() throws Exception {
        when(tagService.suggest(eq(COHORT_ID), any(), eq(PRINCIPAL)))
                .thenReturn(Collections.emptyList());

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/tags", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test
    @DisplayName("GET /api/community/cohorts/{cohortId}/tags response shape matches snake_case contract")
    void listTags_responseShape_matchesContract() throws Exception {
        when(tagService.suggest(eq(COHORT_ID), any(), eq(PRINCIPAL)))
                .thenReturn(List.of(new TagResponse(TAG_ID, "Spring Boot", "spring-boot", 12)));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/tags", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(TAG_ID.toString()))
                .andExpect(jsonPath("$[0].name").value("Spring Boot"))
                .andExpect(jsonPath("$[0].normalized_name").value("spring-boot"))
                .andExpect(jsonPath("$[0].usage_count").value(12));
    }

    @Test
    @DisplayName("GET /api/community/cohorts/{cohortId}/tags?q=c%23 passes special chars to service")
    void listTags_withSpecialCharsPrefix_passesQuery() throws Exception {
        when(tagService.suggest(eq(COHORT_ID), eq("c#"), eq(PRINCIPAL)))
                .thenReturn(List.of(new TagResponse(TAG_ID, "c#", "c-sharp", 3)));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/tags", COHORT_ID)
                        .param("q", "c#")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());

        verify(tagService).suggest(eq(COHORT_ID), eq("c#"), eq(PRINCIPAL));
    }
}
