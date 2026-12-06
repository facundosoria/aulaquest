package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.controllers.CourseMentorController;
import com.utn.tpi.roadmap.dtos.CourseMentorDtos.CourseMentorView;
import com.utn.tpi.roadmap.services.CourseMentorService;
import org.junit.jupiter.api.Test;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-69.2 (HU-69): contrato web del personaje guía del curso. Lo lee cualquier usuario;
 * lo cambia el PROFESSOR dueño, ADMIN o GESTOR.
 */
@WebMvcTest(CourseMentorController.class)
@Import({SecurityConfig.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class CourseMentorControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Cuerpo de ejemplo: nombre y aspecto canoso. */
    private static final String BODY = "{\"name\":\"Hernán\",\"look\":{\"hairColor\":\"#d4d4d8\"}}";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Lógica del personaje, simulada. */
    @MockitoBean
    private CourseMentorService mentorService;

    /** Dueño de la cohorte, simulado. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Cohorte de la URL. */
    private final UUID courseId = UUID.randomUUID();

    /** Usuario del header del Gateway. */
    private final UUID userId = UUID.randomUUID();

    @Test
    void studentReadsTheMentorInSnakeCaseEnvelope() throws Exception {
        when(mentorService.mentorOf(courseId))
                .thenReturn(new CourseMentorView("Hernán", Map.of("hairColor", "#d4d4d8")));

        mvc.perform(get(mentorUrl()).with(actingAs(Roles.STUDENT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Hernán"))
                .andExpect(jsonPath("$.data.look.hairColor").value("#d4d4d8"));
    }

    @Test
    void courseWithoutMentorAnswersNullsForTheDefaults() throws Exception {
        when(mentorService.mentorOf(courseId)).thenReturn(CourseMentorView.DEFAULT);

        mvc.perform(get(mentorUrl()).with(actingAs(Roles.COURSE_PROFESSOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").isEmpty())
                .andExpect(jsonPath("$.data.look").isEmpty());
    }

    @Test
    void ownerProfessorSavesTheMentor() throws Exception {
        when(ownership.isOwner(userId, courseId)).thenReturn(true);
        when(mentorService.save(courseId, "Hernán", Map.of("hairColor", "#d4d4d8"), userId))
                .thenReturn(new CourseMentorView("Hernán", Map.of("hairColor", "#d4d4d8")));

        mvc.perform(save(BODY).with(actingAs(Roles.COURSE_PROFESSOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Hernán"));
    }

    @Test
    void professorWhoDoesNotOwnTheCourseIsForbidden() throws Exception {
        when(ownership.isOwner(userId, courseId)).thenReturn(false);

        mvc.perform(save(BODY).with(actingAs(Roles.COURSE_PROFESSOR)))
                .andExpect(status().isForbidden());
        verify(mentorService, never()).save(any(), any(), any(), any());
    }

    @Test
    void adminAndGestorSaveWithoutOwningTheCourse() throws Exception {
        when(mentorService.save(courseId, "Hernán", Map.of("hairColor", "#d4d4d8"), userId))
                .thenReturn(new CourseMentorView("Hernán", null));

        mvc.perform(save(BODY).with(actingAs(Roles.ADMIN))).andExpect(status().isOk());
        mvc.perform(save(BODY).with(actingAs(Roles.GESTOR))).andExpect(status().isOk());
        verify(ownership, never()).isOwner(any(), any());
    }

    @Test
    void studentCannotChangeTheMentor() throws Exception {
        mvc.perform(save(BODY).with(actingAs(Roles.STUDENT))).andExpect(status().isForbidden());
        verify(mentorService, never()).save(any(), any(), any(), any());
    }

    @Test
    void nameLongerThanTheLimitIsRejected() throws Exception {
        when(ownership.isOwner(userId, courseId)).thenReturn(true);
        String longName = "x".repeat(41);

        mvc.perform(save("{\"name\":\"" + longName + "\"}").with(actingAs(Roles.COURSE_PROFESSOR)))
                .andExpect(status().isBadRequest());
        verify(mentorService, never()).save(any(), any(), any(), any());
    }

    @Test
    void anonymousIsUnauthorized() throws Exception {
        mvc.perform(get(mentorUrl())).andExpect(status().isUnauthorized());
    }

    private String mentorUrl() {
        return API + "/courses/" + courseId + "/mentor";
    }

    private MockHttpServletRequestBuilder save(String body) {
        return put(mentorUrl()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private RequestPostProcessor actingAs(String role) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
