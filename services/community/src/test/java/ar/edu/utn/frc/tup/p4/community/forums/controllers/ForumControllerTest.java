package ar.edu.utn.frc.tup.p4.community.forums.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.forums.dtos.CreateForumRequest;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ForumResponse;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ReorderForumsRequest;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.UpdateForumRequest;
import ar.edu.utn.frc.tup.p4.community.forums.services.ForumService;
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
        ForumControllerTest.WebConfig.class,
        GlobalExceptionHandler.class,
        ForumController.class
})
class ForumControllerTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID FORUM_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, Set.of("ADMIN"));

    @Autowired
    private ForumService forumService;
    private MockMvc mockMvc;

    @Configuration
    @EnableWebMvc
    static class WebConfig implements WebMvcConfigurer {

        @Bean
        ForumService forumService() {
            return mock(ForumService.class);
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
        Mockito.reset(forumService);
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    private ForumResponse sampleForum(final String title) {
        return new ForumResponse(FORUM_ID, COHORT_ID, title, "Descripcion del foro", 1, true, false, USER_ID, Instant.now());
    }

    @Test
    @DisplayName("GET /api/community/cohorts/{cohortId}/forums returns 200 OK and list of forums")
    void listForums_returnsOkAndArray() throws Exception {
        when(forumService.list(eq(COHORT_ID), any())).thenReturn(List.of(sampleForum("General")));

        mockMvc.perform(get("/api/community/cohorts/{cohortId}/forums", COHORT_ID)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(FORUM_ID.toString()))
                .andExpect(jsonPath("$[0].title").value("General"))
                .andExpect(jsonPath("$[0].is_official").value(true));
    }

    @Test
    @DisplayName("POST /api/community/cohorts/{cohortId}/forums returns 201 Created and forum DTO")
    void createForum_withAdminRole_returnsCreated() throws Exception {
        when(forumService.create(eq(COHORT_ID), any(CreateForumRequest.class), any()))
                .thenReturn(sampleForum("Nuevo Foro"));

        final String payload = """
                {
                    "title": "Nuevo Foro",
                    "description": "Descripcion del foro",
                    "display_order": 1
                }
                """;

        mockMvc.perform(post("/api/community/cohorts/{cohortId}/forums", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(FORUM_ID.toString()))
                .andExpect(jsonPath("$.title").value("Nuevo Foro"));
    }

    @Test
    @DisplayName("POST /api/community/cohorts/{cohortId}/forums with blank title returns 422")
    void createForum_withBlankTitle_returnsUnprocessableEntity() throws Exception {
        final String payload = """
                {
                    "title": "   ",
                    "description": "Valida descripcion",
                    "display_order": 0
                }
                """;

        mockMvc.perform(post("/api/community/cohorts/{cohortId}/forums", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'title')]").exists());
    }

    @Test
    @DisplayName("POST /api/community/cohorts/{cohortId}/forums with title exceeding 150 characters returns 422")
    void createForum_withExceededTitleLength_returnsUnprocessableEntity() throws Exception {
        final String longTitle = "a".repeat(151);
        final String payload = String.format("""
                {
                    "title": "%s",
                    "description": "Valida descripcion",
                    "display_order": 0
                }
                """, longTitle);

        mockMvc.perform(post("/api/community/cohorts/{cohortId}/forums", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'title')]").exists());
    }

    @Test
    @DisplayName("POST /api/community/cohorts/{cohortId}/forums with negative display_order returns 422")
    void createForum_withNegativeDisplayOrder_returnsUnprocessableEntity() throws Exception {
        final String payload = """
                {
                    "title": "Foro Valido",
                    "description": "Valida descripcion",
                    "display_order": -1
                }
                """;

        mockMvc.perform(post("/api/community/cohorts/{cohortId}/forums", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'display_order')]").exists());
    }

    @Test
    @DisplayName("POST /api/community/cohorts/{cohortId}/forums with duplicate title returns 409 Conflict")
    void createForum_withDuplicateTitle_returnsConflict() throws Exception {
        when(forumService.create(eq(COHORT_ID), any(CreateForumRequest.class), any()))
                .thenThrow(CommunityException.conflict("A forum with this title already exists in the cohort"));

        final String payload = """
                {
                    "title": "Foro Existente",
                    "description": "Descripcion del foro"
                }
                """;

        mockMvc.perform(post("/api/community/cohorts/{cohortId}/forums", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("POST /api/community/cohorts/{cohortId}/forums with description of 401 characters returns 422")
    void createForum_withExceededDescriptionLength_returnsUnprocessableEntity() throws Exception {
        final String payload = String.format("""
                {
                    "title": "Foro Valido",
                    "description": "%s"
                }
                """, "d".repeat(401));

        mockMvc.perform(post("/api/community/cohorts/{cohortId}/forums", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'description')]").exists());

        verifyNoInteractions(forumService);
    }

    @Test
    @DisplayName("POST /api/community/cohorts/{cohortId}/forums with description of 400 characters returns 201")
    void createForum_withMaximumDescriptionLength_returnsCreated() throws Exception {
        when(forumService.create(eq(COHORT_ID), any(CreateForumRequest.class), any()))
                .thenReturn(sampleForum("Foro Valido"));
        final String payload = String.format("""
                {
                    "title": "Foro Valido",
                    "description": "%s"
                }
                """, "d".repeat(400));

        mockMvc.perform(post("/api/community/cohorts/{cohortId}/forums", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("POST /api/community/cohorts/{cohortId}/forums at the forum limit returns 409 forum-limit-reached")
    void createForum_atTheForumLimit_returnsConflictWithItsOwnTypeAndMax() throws Exception {
        when(forumService.create(eq(COHORT_ID), any(CreateForumRequest.class), any()))
                .thenThrow(CommunityException.forumLimitReached("The cohort already has the maximum of 50 forums", 50));

        mockMvc.perform(post("/api/community/cohorts/{cohortId}/forums", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Foro de mas\"}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/forum-limit-reached"))
                .andExpect(jsonPath("$.code").value("COMMUNITY_FORUM_LIMIT_REACHED"))
                .andExpect(jsonPath("$.params.max").value(50));
    }

    @Test
    @DisplayName("PUT /api/community/cohorts/{cohortId}/forums/order returns 200 OK and the forums in the new order")
    void reorderForums_returnsOkAndForumsInTheNewOrder() throws Exception {
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();
        when(forumService.reorder(eq(COHORT_ID), any(ReorderForumsRequest.class), any()))
                .thenReturn(List.of(
                        new ForumResponse(second, COHORT_ID, "Segundo", null, 0, true, false, USER_ID, Instant.now()),
                        new ForumResponse(first, COHORT_ID, "Primero", null, 1, true, true, USER_ID, Instant.now())));

        final String payload = String.format("""
                {
                    "forum_ids": ["%s", "%s"]
                }
                """, second, first);

        mockMvc.perform(put("/api/community/cohorts/{cohortId}/forums/order", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(second.toString()))
                .andExpect(jsonPath("$[0].display_order").value(0))
                .andExpect(jsonPath("$[1].id").value(first.toString()))
                .andExpect(jsonPath("$[1].is_archived").value(true));

        final ArgumentCaptor<ReorderForumsRequest> captor = ArgumentCaptor.forClass(ReorderForumsRequest.class);
        verify(forumService).reorder(eq(COHORT_ID), captor.capture(), eq(PRINCIPAL));
        assertThat(captor.getValue().forumIds()).containsExactly(second, first);
    }

    @Test
    @DisplayName("PUT /api/community/cohorts/{cohortId}/forums/order with empty forum_ids returns 422")
    void reorderForums_withEmptyList_returnsUnprocessableEntity() throws Exception {
        mockMvc.perform(put("/api/community/cohorts/{cohortId}/forums/order", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"forum_ids\": []}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'forum_ids')]").exists());

        verifyNoInteractions(forumService);
    }

    @Test
    @DisplayName("PUT /api/community/cohorts/{cohortId}/forums/order without forum_ids returns 422")
    void reorderForums_withoutForumIds_returnsUnprocessableEntity() throws Exception {
        mockMvc.perform(put("/api/community/cohorts/{cohortId}/forums/order", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[?(@.field == 'forum_ids')]").exists());

        verifyNoInteractions(forumService);
    }

    @Test
    @DisplayName("PUT /api/community/cohorts/{cohortId}/forums/order with a null element returns 422")
    void reorderForums_withNullElement_returnsUnprocessableEntity() throws Exception {
        mockMvc.perform(put("/api/community/cohorts/{cohortId}/forums/order", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"forum_ids\": [null]}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));

        verifyNoInteractions(forumService);
    }

    @Test
    @DisplayName("PUT /api/community/cohorts/{cohortId}/forums/order when the set is not exact returns 422")
    void reorderForums_whenSetIsNotExact_returnsUnprocessableEntity() throws Exception {
        when(forumService.reorder(eq(COHORT_ID), any(ReorderForumsRequest.class), any()))
                .thenThrow(CommunityException.validationFailed("forum_ids must list every forum of the cohort"));

        mockMvc.perform(put("/api/community/cohorts/{cohortId}/forums/order", COHORT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"forum_ids\": [\"" + FORUM_ID + "\"]}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"));
    }

    @Test
    @DisplayName("PATCH /api/community/forums/{forumId} updates title and description and returns 200 OK")
    void updateForum_updatesTitleAndDescription_returnsOk() throws Exception {
        when(forumService.update(eq(FORUM_ID), any(UpdateForumRequest.class), any()))
                .thenReturn(sampleForum("Titulo Actualizado"));

        final String payload = """
                {
                    "title": "Titulo Actualizado",
                    "description": "Nueva descripcion"
                }
                """;

        mockMvc.perform(patch("/api/community/forums/{forumId}", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Titulo Actualizado"));
    }

    @Test
    @DisplayName("PATCH /api/community/forums/{forumId} with description of 401 characters returns 422")
    void updateForum_withExceededDescriptionLength_returnsUnprocessableEntity() throws Exception {
        final String payload = String.format("""
                {
                    "description": "%s"
                }
                """, "d".repeat(401));

        mockMvc.perform(patch("/api/community/forums/{forumId}", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.errors[?(@.field == 'description')]").exists());

        verifyNoInteractions(forumService);
    }

    @Test
    @DisplayName("PATCH /api/community/forums/{forumId} with description of 400 characters returns 200 OK")
    void updateForum_withMaximumDescriptionLength_returnsOk() throws Exception {
        when(forumService.update(eq(FORUM_ID), any(UpdateForumRequest.class), any()))
                .thenReturn(sampleForum("Titulo"));
        final String payload = String.format("""
                {
                    "description": "%s"
                }
                """, "d".repeat(400));

        mockMvc.perform(patch("/api/community/forums/{forumId}", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("PATCH /api/community/forums/{forumId} without description is not validated against the limit")
    void updateForum_withoutDescription_returnsOk() throws Exception {
        when(forumService.update(eq(FORUM_ID), any(UpdateForumRequest.class), any()))
                .thenReturn(sampleForum("Titulo"));

        mockMvc.perform(patch("/api/community/forums/{forumId}", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"is_archived\": true}")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("DELETE /api/community/forums/{forumId} without posts returns 204 No Content")
    void deleteForum_withoutPosts_returnsNoContent() throws Exception {
        mockMvc.perform(delete("/api/community/forums/{forumId}", FORUM_ID))
                .andExpect(status().isNoContent());

        verify(forumService).delete(eq(FORUM_ID), any());
    }

    @Test
    @DisplayName("DELETE /api/community/forums/{forumId} with posts returns 409 Conflict")
    void deleteForum_withPosts_returnsConflict() throws Exception {
        doThrow(CommunityException.conflict("The forum has posts and can only be archived"))
                .when(forumService).delete(eq(FORUM_ID), any());

        mockMvc.perform(delete("/api/community/forums/{forumId}", FORUM_ID))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("PATCH /api/community/forums/{forumId} when forum missing returns 404 Not Found")
    void updateForum_whenMissing_returnsNotFound() throws Exception {
        when(forumService.update(eq(FORUM_ID), any(UpdateForumRequest.class), any()))
                .thenThrow(CommunityException.notFound("Forum not found"));

        final String payload = """
                {
                    "title": "Titulo"
                }
                """;

        mockMvc.perform(patch("/api/community/forums/{forumId}", FORUM_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }
}
