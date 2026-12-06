package com.utn.tpi.roadmap.controllers;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.security.CohortOwnershipGuard;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.dtos.ChallengeWindowResponse;
import com.utn.tpi.roadmap.services.ChallengeWindowService;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.function.Supplier;

import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ChallengeWindowController.class)
@Import({SecurityConfig.class, CohortOwnershipGuard.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class ChallengeWindowControllerTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ChallengeWindowService windowService;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private RoadmapResolver roadmaps;

    @MockitoBean
    private RoadmapAuthorizationService authorization;

    private final UUID courseCohortId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();

    @Test
    @DisplayName("permite consulta a servicio con scope roadmap.restrictions.read")
    void getChallengeWindow_should_allowWithServiceScope() throws Exception {
        OffsetDateTime from = OffsetDateTime.of(2026, 10, 15, 8, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime until = OffsetDateTime.of(2026, 10, 22, 23, 59, 59, 0, ZoneOffset.UTC);
        when(windowService.resolveWindow(courseCohortId, challengeId, null))
                .thenReturn(new ChallengeWindowResponse(challengeId, courseCohortId, from, until));

        mvc.perform(get(API + "/courses/{courseCohortId}/challenges/{challengeId}/window",
                        courseCohortId, challengeId)
                        .with(actingAsService("roadmap.restrictions.read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.challenge_id").value(challengeId.toString()))
                .andExpect(jsonPath("$.data.course_cohort_id").value(courseCohortId.toString()))
                .andExpect(jsonPath("$.data.from").value("2026-10-15T08:00:00Z"))
                .andExpect(jsonPath("$.data.until").value("2026-10-22T23:59:59Z"));

        verify(windowService).resolveWindow(courseCohortId, challengeId, null);
    }

    @Test
    @DisplayName("permite consulta a profesor dueño de la cohorte")
    void getChallengeWindow_should_allowProfessor() throws Exception {
        UUID professorId = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseCohortId)).thenReturn(true);
        when(windowService.resolveWindow(courseCohortId, challengeId, null))
                .thenReturn(new ChallengeWindowResponse(challengeId, courseCohortId, null, null));

        mvc.perform(get(API + "/courses/{courseCohortId}/challenges/{challengeId}/window",
                        courseCohortId, challengeId)
                        .with(actingAsUser(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk());

        verify(ownership).isOwner(professorId, courseCohortId);
        verify(windowService).resolveWindow(courseCohortId, challengeId, null);
    }

    @Test
    @DisplayName("rechaza a un profesor de otra cohorte")
    void getChallengeWindow_should_rejectForeignProfessor() throws Exception {
        UUID professorId = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseCohortId)).thenReturn(false);

        mvc.perform(get(API + "/courses/{courseCohortId}/challenges/{challengeId}/window",
                        courseCohortId, challengeId)
                        .with(actingAsUser(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(windowService);
    }

    @Test
    @DisplayName("permite consulta a ADMIN sin ser dueño")
    void getChallengeWindow_should_allowAdmin() throws Exception {
        when(windowService.resolveWindow(courseCohortId, challengeId, null))
                .thenReturn(new ChallengeWindowResponse(challengeId, courseCohortId, null, null));

        mvc.perform(get(API + "/courses/{courseCohortId}/challenges/{challengeId}/window",
                        courseCohortId, challengeId)
                        .with(actingAsUser(Roles.ADMIN, UUID.randomUUID())))
                .andExpect(status().isOk());

        verifyNoInteractions(ownership);
        verify(windowService).resolveWindow(courseCohortId, challengeId, null);
    }

    @Test
    @DisplayName("rechaza servicio sin el scope roadmap.restrictions.read")
    void getChallengeWindow_should_rejectServiceWithoutScope() throws Exception {
        mvc.perform(get(API + "/courses/{courseCohortId}/challenges/{challengeId}/window",
                        courseCohortId, challengeId)
                        .with(actingAsService("other.scope")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(windowService);
    }

    @Test
    @DisplayName("rechaza a un estudiante")
    void getChallengeWindow_should_rejectStudent() throws Exception {
        org.mockito.Mockito.doThrow(new AccessDeniedException("denied"))
                .when(authorization).requireChallengeWindowRead();

        mvc.perform(get(API + "/courses/{courseCohortId}/challenges/{challengeId}/window",
                        courseCohortId, challengeId)
                        .with(actingAsUser(Roles.STUDENT, UUID.randomUUID())))
                .andExpect(status().isForbidden());

        verifyNoInteractions(windowService);
    }

    @Test
    @DisplayName("pasa el node_id para desambiguar el nodo del desafío")
    void getChallengeWindow_should_forwardTheRequestedNode() throws Exception {
        UUID nodeId = UUID.randomUUID();
        when(windowService.resolveWindow(courseCohortId, challengeId, nodeId))
                .thenReturn(new ChallengeWindowResponse(challengeId, courseCohortId, null, null));

        mvc.perform(get(API + "/courses/{courseCohortId}/challenges/{challengeId}/window",
                        courseCohortId, challengeId)
                        .param("node_id", nodeId.toString())
                        .with(actingAsService("roadmap.restrictions.read")))
                .andExpect(status().isOk());

        verify(windowService).resolveWindow(courseCohortId, challengeId, nodeId);
    }

    private static RequestPostProcessor actingAsService(String scopes) {
        return request -> {
            request.addHeader("X-Principal-Type", "service");
            request.addHeader("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString());
            request.addHeader("X-Service-Id", "community-service");
            request.addHeader("X-Service-Scopes", scopes);
            return request;
        };
    }

    private static RequestPostProcessor actingAsUser(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
