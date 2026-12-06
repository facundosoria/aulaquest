package com.utn.tpi.roadmap.controllers;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.dtos.RankingSettings;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.models.RankingVisibility;
import com.utn.tpi.roadmap.security.CohortOwnershipGuard;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import com.utn.tpi.roadmap.services.CourseRankingSettingsService;
import com.utn.tpi.roadmap.services.RankingService;
import com.utn.tpi.roadmap.services.StudentRankingDisclosure;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code /courses/{courseId}/ranking/settings}: solo el profesor dueño de la cohorte lee, previsualiza
 * y guarda los ajustes del ranking; una cohorte archivada no se puede modificar.
 */
@WebMvcTest(CourseRankingSettingsController.class)
@Import({SecurityConfig.class, CohortOwnershipGuard.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class CourseRankingSettingsControllerTest {

    private static final String API = "/api/roadmap/courses/{courseId}/ranking/settings";

    private static final String BODY = "{\"visibility\":\"FULL\",\"order\":\"XP\"}";

    private static final RankingSettings FULL_XP = new RankingSettings(RankingVisibility.FULL, RankingOrder.XP);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CourseRankingSettingsService settings;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private RankingService ranking;

    @MockitoBean
    private StudentRankingDisclosure disclosure;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
            "[-1,80,50]", "[0,101,50]", "[0,80,-1]", "[1.5,80,50]", "[0,null,50]"
    })
    void rejectsInvalidRulesBeforeSavingOrPreviewing(String values) throws Exception {
        String[] fields = values.substring(1, values.length() - 1).split(",");
        String body = """
                {"visibility":"FULL","order":"XP","rules":{"max_lost_lives":%s,"promotion_pct":%s,"risk_pct":%s}}
                """.formatted((Object[]) fields);
        for (var request : java.util.List.of(put(API, course), post(API + "/preview/{id}", course, UUID.randomUUID()))) {
            mvc.perform(request.with(actingAs(Roles.COURSE_PROFESSOR, professor))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(settings, ranking);
    }

    @BeforeEach
    void setUp() {
        when(ownership.isInOrganization(eq(course), any())).thenReturn(true);
        when(ownership.isOwner(professor, course)).thenReturn(true);
    }

    @Test
    @DisplayName("GET devuelve los ajustes efectivos de la cohorte")
    void getReturnsSettings() throws Exception {
        when(ranking.settingsOf(course)).thenReturn(RankingSettings.DEFAULT);

        mvc.perform(get(API, course).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.visibility").value("COMPACT"))
                .andExpect(jsonPath("$.data.order").value("XP"));
    }

    @Test
    @DisplayName("un profesor que no es dueño: 403 course.not-owner y no se lee nada")
    void notOwnerIsForbidden() throws Exception {
        UUID stranger = UUID.randomUUID();

        mvc.perform(get(API, course).with(actingAs(Roles.COURSE_PROFESSOR, stranger)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(ranking);
    }

    @Test
    @DisplayName("una cohorte de otra organización: 404 y no se lee nada")
    void otherOrganizationIsNotFound() throws Exception {
        when(ownership.isInOrganization(eq(course), any())).thenReturn(false);

        mvc.perform(get(API, course).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isNotFound());
        verifyNoInteractions(ranking);
    }

    @Test
    @DisplayName("un alumno no puede leer los ajustes: 403")
    void studentIsForbidden() throws Exception {
        mvc.perform(get(API, course).with(actingAs(Roles.STUDENT, UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PUT guarda los ajustes y los devuelve")
    void putSaves() throws Exception {
        when(settings.save(course, FULL_XP)).thenReturn(FULL_XP);

        mvc.perform(put(API, course).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.visibility").value("FULL"));
        verify(settings).save(course, FULL_XP);
    }

    @Test
    @DisplayName("PUT ignora NAME en la vista completa y conserva los demás ajustes")
    void putSavesHiddenFields() throws Exception {
        RankingSettings requested = new RankingSettings(RankingVisibility.FULL, RankingOrder.XP,
                Set.of(RankingSettings.RankingField.NAME), Set.of(RankingSettings.RankingField.XP));
        when(settings.save(course, requested)).thenReturn(requested);

        mvc.perform(put(API, course).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visibility\":\"FULL\",\"order\":\"XP\","
                                + "\"compact_hidden_fields\":[\"NAME\"],\"full_hidden_fields\":[\"NAME\",\"XP\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.compact_hidden_fields[0]").value("NAME"))
                .andExpect(jsonPath("$.data.full_hidden_fields[0]").value("XP"))
                .andExpect(jsonPath("$.data.full_hidden_fields[1]").doesNotExist());
        verify(settings).save(course, requested);
    }

    @Test
    @DisplayName("PUT en una cohorte archivada: 409 course.archived y no se guarda")
    void putArchivedIsConflict() throws Exception {
        when(ownership.isArchived(course)).thenReturn(true);

        mvc.perform(put(API, course).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict());
        verify(settings, never()).save(any(), any());
    }

    @Test
    @DisplayName("PUT sin visibility: 400 y no se guarda")
    void putMissingFieldIsBadRequest() throws Exception {
        mvc.perform(put(API, course).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"order\":\"XP\"}"))
                .andExpect(status().isBadRequest());
        verify(settings, never()).save(any(), any());
    }

    @Test
    @DisplayName("la vista previa calcula con los ajustes sin guardar")
    void previewUsesUnsavedSettings() throws Exception {
        UUID student = UUID.randomUUID();

        mvc.perform(post(API + "/preview/{studentId}", course, student)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());
        verify(ranking).preview(course, student, FULL_XP);
        verifyNoInteractions(settings);
    }

    @Test
    @DisplayName("la vista previa también exige ser dueño")
    void previewRequiresOwner() throws Exception {
        mvc.perform(post(API + "/preview/{studentId}", course, UUID.randomUUID())
                        .with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        verifyNoInteractions(ranking);
    }

    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
