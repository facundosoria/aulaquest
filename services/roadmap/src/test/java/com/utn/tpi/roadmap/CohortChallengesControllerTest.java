package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.OwnershipUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.controllers.CohortChallengesController;
import com.utn.tpi.roadmap.dtos.CohortChallengesDtos.CohortChallengeItem;
import com.utn.tpi.roadmap.security.CohortOwnershipGuard;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import com.utn.tpi.roadmap.services.CohortChallengesService;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contrato web de {@code GET /courses/{courseId}/challenges}: alumno matriculado,
 * profesor dueño, ADMIN y GESTOR; el resto, 403; sin identidad, 401.
 */
@WebMvcTest(CohortChallengesController.class)
@Import({SecurityConfig.class, CohortOwnershipGuard.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class CohortChallengesControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CohortChallengesService challenges;

    @MockitoBean
    private EnrollmentResolver enrollments;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private final UUID courseId = UUID.randomUUID();

    private final UUID userId = UUID.randomUUID();

    private final UUID challengeId = UUID.randomUUID();

    @Test
    void enrolledStudentGetsTheChallengesInSnakeCase() throws Exception {
        when(challenges.list(eq(courseId), anyBoolean())).thenReturn(List.of(new CohortChallengeItem(challengeId, "Bucles")));

        mvc.perform(get(url()).with(actingAs(Roles.STUDENT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].challenge_id").value(challengeId.toString()))
                .andExpect(jsonPath("$.data[0].title").value("Bucles"));
        verify(enrollments).requireEnrolled(courseId, userId);
    }

    @Test
    void notEnrolledStudentIsForbidden() throws Exception {
        doThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseId))
                .when(enrollments).requireEnrolled(courseId, userId);

        mvc.perform(get(url()).with(actingAs(Roles.STUDENT)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(challenges);
    }

    @Test
    void ownerProfessorGetsTheChallenges() throws Exception {
        when(ownership.isOwner(userId, courseId)).thenReturn(true);
        when(challenges.list(eq(courseId), anyBoolean())).thenReturn(List.of(new CohortChallengeItem(challengeId, "Bucles")));

        mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].challenge_id").value(challengeId.toString()));
        verifyNoInteractions(enrollments);
    }

    @Test
    void notOwnerProfessorIsForbidden() throws Exception {
        when(ownership.isOwner(userId, courseId)).thenReturn(false);

        mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR)))
                .andExpect(status().isForbidden());
        verifyNoInteractions(challenges);
    }

    @Test
    void adminGetsTheChallengesWithoutOwnershipCheck() throws Exception {
        when(challenges.list(eq(courseId), anyBoolean())).thenReturn(List.of());

        mvc.perform(get(url()).with(actingAs(Roles.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        verify(ownership, never()).isOwner(any(), any());
    }

    @Test
    void gestorGetsTheChallengesWithoutOwnershipCheck() throws Exception {
        when(challenges.list(eq(courseId), anyBoolean())).thenReturn(List.of());

        mvc.perform(get(url()).with(actingAs(Roles.GESTOR)))
                .andExpect(status().isOk());
        verify(ownership, never()).isOwner(any(), any());
    }

    @Test
    void anonymousIsUnauthorized() throws Exception {
        mvc.perform(get(url())).andExpect(status().isUnauthorized());
    }

    @Test
    void titleTravelsAsNullWhenTheMotorWasDown() throws Exception {
        when(challenges.list(eq(courseId), anyBoolean())).thenReturn(List.of(new CohortChallengeItem(challengeId, null)));

        mvc.perform(get(url()).with(actingAs(Roles.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].challenge_id").value(challengeId.toString()))
                .andExpect(jsonPath("$.data[0].title").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void studentGetsStrictModeAndStaffGetsDegradedMode() throws Exception {
        when(ownership.isOwner(userId, courseId)).thenReturn(true);
        when(challenges.list(eq(courseId), anyBoolean())).thenReturn(List.of());

        mvc.perform(get(url()).with(actingAs(Roles.STUDENT))).andExpect(status().isOk());
        verify(challenges).list(courseId, false);
        mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR))).andExpect(status().isOk());
        mvc.perform(get(url()).with(actingAs(Roles.ADMIN))).andExpect(status().isOk());
        mvc.perform(get(url()).with(actingAs(Roles.GESTOR))).andExpect(status().isOk());
        verify(challenges, org.mockito.Mockito.times(3)).list(courseId, true);
    }

    @Test
    void studentGetsServiceUnavailableWhenTheMotorIsDown() throws Exception {
        when(challenges.list(courseId, false))
                .thenThrow(new MotorCatalogUnavailableException(new IllegalStateException("Motor caído")));

        mvc.perform(get(url()).with(actingAs(Roles.STUDENT)))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void coursesDownOnOwnershipIsServiceUnavailable() throws Exception {
        when(ownership.isOwner(any(), any()))
                .thenThrow(new OwnershipUnavailableException(
                        new IllegalStateException("Courses caído")));

        mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR)))
                .andExpect(status().isServiceUnavailable());
    }

    private String url() {
        return API + "/courses/" + courseId + "/challenges";
    }

    private RequestPostProcessor actingAs(String role) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            return request;
        };
    }
}
