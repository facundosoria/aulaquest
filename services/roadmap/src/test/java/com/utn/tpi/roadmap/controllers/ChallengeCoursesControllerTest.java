package com.utn.tpi.roadmap.controllers;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.OwnershipUnavailableException;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.dtos.ChallengeCourseDto;
import com.utn.tpi.roadmap.dtos.ChallengeWorldDto;
import com.utn.tpi.roadmap.models.Biome;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.services.ChallengeCoursesService;
import com.utn.tpi.roadmap.common.web.ApiExceptionHandler;
import org.junit.jupiter.api.Test;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas de integración del endpoint de cursos por desafío (#216).
 */
@WebMvcTest(ChallengeCoursesController.class)
@Import({SecurityConfig.class, ApiExceptionHandler.class, LegacyRolePlatformAccess.class,
        ChallengeCoursesService.class})
@EnableWebSecurity
class ChallengeCoursesControllerTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private NodeRepository nodeRepository;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private final UUID challengeId = UUID.randomUUID();
    private final UUID courseId = UUID.randomUUID();
    private final UUID otherCourseId = UUID.randomUUID();
    private final UUID nodeId = UUID.randomUUID();
    private final UUID professorId = UUID.randomUUID();

    @Test
    void returnsAssociatedCoursesForProfessor() throws Exception {
        when(nodeRepository.findCoursesByChallengeId(challengeId))
                .thenReturn(List.of(new ChallengeCourseDto(courseId, nodeId)));
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);

        mvc.perform(get(API + "/challenges/" + challengeId + "/courses")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].course_id").value(courseId.toString()))
                .andExpect(jsonPath("$.data[0].node_id").value(nodeId.toString()));
    }

    @Test
    void professorOnlySeesOwnedCourses() throws Exception {
        when(nodeRepository.findCoursesByChallengeId(challengeId))
                .thenReturn(List.of(new ChallengeCourseDto(courseId, nodeId),
                        new ChallengeCourseDto(otherCourseId, nodeId)));
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(ownership.isOwner(professorId, otherCourseId)).thenReturn(false);

        mvc.perform(get(API + "/challenges/" + challengeId + "/courses")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].course_id").value(courseId.toString()));
    }

    @Test
    void adminSeesEveryCourseWithoutOwnership() throws Exception {
        when(nodeRepository.findCoursesByChallengeId(challengeId))
                .thenReturn(List.of(new ChallengeCourseDto(courseId, nodeId),
                        new ChallengeCourseDto(otherCourseId, nodeId)));

        mvc.perform(get(API + "/challenges/" + challengeId + "/courses")
                        .with(actingAs(Roles.ADMIN, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
    }

    @Test
    void ownershipUnavailableReturnsServiceUnavailable() throws Exception {
        when(nodeRepository.findCoursesByChallengeId(challengeId))
                .thenReturn(List.of(new ChallengeCourseDto(courseId, nodeId)));
        when(ownership.isOwner(professorId, courseId))
                .thenThrow(new OwnershipUnavailableException(new IllegalStateException("courses down")));

        mvc.perform(get(API + "/challenges/" + challengeId + "/courses")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void returnsEmptyListWhenNoCourseAssigned() throws Exception {
        when(nodeRepository.findCoursesByChallengeId(challengeId)).thenReturn(List.of());

        mvc.perform(get(API + "/challenges/" + challengeId + "/courses")
                        .with(actingAs(Roles.ADMIN, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void gestorCanAccessEndpoint() throws Exception {
        when(nodeRepository.findCoursesByChallengeId(challengeId))
                .thenReturn(List.of(new ChallengeCourseDto(courseId, nodeId)));

        mvc.perform(get(API + "/challenges/" + challengeId + "/courses")
                        .with(actingAs(Roles.GESTOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void studentIsForbidden() throws Exception {
        mvc.perform(get(API + "/challenges/" + challengeId + "/courses")
                        .with(actingAs(Roles.STUDENT, professorId)))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousIsUnauthorized() throws Exception {
        mvc.perform(get(API + "/challenges/" + challengeId + "/courses"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidUuidReturnsBadRequest() throws Exception {
        mvc.perform(get(API + "/challenges/invalid-uuid/courses")
                        .with(actingAs(Roles.ADMIN, professorId)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void studentCanGetWorldOfChallenge() throws Exception {
        UUID sectionId = UUID.randomUUID();
        when(nodeRepository.findWorldsByChallengeId(challengeId, null))
                .thenReturn(List.of(new ChallengeWorldDto(challengeId, sectionId, courseId, Biome.SNOW)));

        mvc.perform(get(API + "/challenges/" + challengeId + "/world")
                        .with(actingAs(Roles.STUDENT, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.challenge_id").value(challengeId.toString()))
                .andExpect(jsonPath("$.data.section_id").value(sectionId.toString()))
                .andExpect(jsonPath("$.data.course_id").value(courseId.toString()))
                .andExpect(jsonPath("$.data.world").value("SNOW"));
    }

    @Test
    void worldFilteredByCourseReturnsSpecificCourseWorld() throws Exception {
        UUID sectionId = UUID.randomUUID();
        when(nodeRepository.findWorldsByChallengeId(challengeId, courseId))
                .thenReturn(List.of(new ChallengeWorldDto(challengeId, sectionId, courseId, Biome.JAPAN)));

        mvc.perform(get(API + "/challenges/" + challengeId + "/world")
                        .param("course_id", courseId.toString())
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.world").value("JAPAN"));
    }

    @Test
    void worldReturnsNotFoundWhenChallengeNotAssigned() throws Exception {
        when(nodeRepository.findWorldsByChallengeId(challengeId, null))
                .thenReturn(List.of());

        mvc.perform(get(API + "/challenges/" + challengeId + "/world")
                        .with(actingAs(Roles.STUDENT, professorId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROADMAP_CHALLENGE_NOT_FOUND_IN_ROADMAP"))
                .andExpect(jsonPath("$.params.challengeId").value(challengeId.toString()));
    }

    @Test
    void worldAnonymousIsUnauthorized() throws Exception {
        mvc.perform(get(API + "/challenges/" + challengeId + "/world"))
                .andExpect(status().isUnauthorized());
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
