package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.controllers.ProfessorCharacterController;
import com.utn.tpi.roadmap.dtos.ProfessorCharacterDtos.ProfessorCharacterView;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.ProfessorCharacterService;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProfessorCharacterController.class)
@Import({SecurityConfig.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class ProfessorCharacterControllerTest {

    private static final String API = "/api/roadmap";
    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ProfessorCharacterService characterService;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private EnrollmentResolver enrollments;

    @Test
    void getMyCharacterReturnsCharacterViewForProfessor() throws Exception {
        when(characterService.characterOf(PROFESSOR_ID))
                .thenReturn(new ProfessorCharacterView(PROFESSOR_ID, "Juan Pérez", Map.of("characterClass", "Knight"), List.of("Hola")));

        mvc.perform(get(API + "/professors/me/character").with(actingAs(PROFESSOR_ID, Roles.COURSE_PROFESSOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.professor_id").value(PROFESSOR_ID.toString()))
                .andExpect(jsonPath("$.data.professor_name").value("Juan Pérez"))
                .andExpect(jsonPath("$.data.dialogues[0]").value("Hola"));
    }

    @Test
    void getMyCharacterDeniesStudent() throws Exception {
        mvc.perform(get(API + "/professors/me/character").with(actingAs(STUDENT_ID, Roles.STUDENT)))
                .andExpect(status().isForbidden());
    }

    @Test
    void putMyCharacterAllowsProfessor() throws Exception {
        String body = """
                {
                    "avatar": { "characterClass": "Knight" },
                    "dialogues": ["Hola, soy Juan", "Segunda frase"]
                }
                """;

        when(characterService.save(eq(PROFESSOR_ID), any()))
                .thenReturn(new ProfessorCharacterView(PROFESSOR_ID, "Juan Pérez", Map.of("characterClass", "Knight"), List.of("Hola, soy Juan", "Segunda frase")));

        mvc.perform(put(API + "/professors/me/character").with(actingAs(PROFESSOR_ID, Roles.COURSE_PROFESSOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dialogues[0]").value("Hola, soy Juan"));
    }

    @Test
    void putMyCharacterDeniesStudent() throws Exception {
        String body = """
                {
                    "avatar": { "characterClass": "Knight" },
                    "dialogues": ["Hola"]
                }
                """;

        mvc.perform(put(API + "/professors/me/character").with(actingAs(PROFESSOR_ID, Roles.STUDENT))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void getCohortProfessorsCharactersAllowsEnrolledStudent() throws Exception {
        when(characterService.charactersOfCohort(COHORT_ID))
                .thenReturn(List.of(
                        new ProfessorCharacterView(PROFESSOR_ID, "Juan Pérez", Map.of("characterClass", "Knight"), List.of("Frase 1"))
                ));

        mvc.perform(get(API + "/cohorts/" + COHORT_ID + "/professors/characters").with(actingAs(STUDENT_ID, Roles.STUDENT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].professor_id").value(PROFESSOR_ID.toString()))
                .andExpect(jsonPath("$.data[0].professor_name").value("Juan Pérez"));
    }

    @Test
    void getCohortProfessorsCharactersWorksOnCoursesPath() throws Exception {
        when(characterService.charactersOfCohort(COHORT_ID))
                .thenReturn(List.of(
                        new ProfessorCharacterView(PROFESSOR_ID, "Juan Pérez", Map.of("characterClass", "Knight"), List.of("Frase 1"))
                ));

        mvc.perform(get(API + "/courses/" + COHORT_ID + "/professors/characters").with(actingAs(STUDENT_ID, Roles.STUDENT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].professor_id").value(PROFESSOR_ID.toString()));
    }

    @Test
    void getCohortProfessorsCharactersDeniesUnenrolledStudent() throws Exception {
        doThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", COHORT_ID))
                .when(enrollments).requireEnrolled(COHORT_ID, STUDENT_ID);

        mvc.perform(get(API + "/cohorts/" + COHORT_ID + "/professors/characters").with(actingAs(STUDENT_ID, Roles.STUDENT)))
                .andExpect(status().isForbidden());
    }

    @Test
    void getMyCharacterRequiresAuthentication() throws Exception {
        mvc.perform(get(API + "/professors/me/character"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void putMyCharacterRejectsMoreThanThreeDialogues() throws Exception {
        String invalidBody = """
                {
                    "avatar": { "characterClass": "Knight" },
                    "dialogues": ["1", "2", "3", "4"]
                }
                """;

        mvc.perform(put(API + "/professors/me/character").with(actingAs(PROFESSOR_ID, Roles.COURSE_PROFESSOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidBody))
                .andExpect(status().isBadRequest());
    }

    @Test
    void putMyCharacterRejectsBlankDialogue() throws Exception {
        String invalidBody = """
                {
                    "avatar": { "characterClass": "Knight" },
                    "dialogues": ["   "]
                }
                """;

        mvc.perform(put(API + "/professors/me/character").with(actingAs(PROFESSOR_ID, Roles.COURSE_PROFESSOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidBody))
                .andExpect(status().isBadRequest());
    }

    @Test
    void putMyCharacterRejectsMissingAvatar() throws Exception {
        String invalidBody = """
                {
                    "dialogues": ["Hola"]
                }
                """;

        mvc.perform(put(API + "/professors/me/character").with(actingAs(PROFESSOR_ID, Roles.COURSE_PROFESSOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidBody))
                .andExpect(status().isBadRequest());
    }

    private static RequestPostProcessor actingAs(UUID userId, String role) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
