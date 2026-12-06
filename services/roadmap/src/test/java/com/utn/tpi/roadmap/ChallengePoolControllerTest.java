package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CohortsUnavailableException;
import com.utn.tpi.roadmap.clients.courses.CourseCohortsClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorChallenge;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.controllers.ChallengePoolController;
import com.utn.tpi.roadmap.models.NodeType;
import org.junit.jupiter.api.Test;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-47: contrato web del pool de desafíos. El PROFESSOR dueño de la cohorte
 * ve solo sus desafíos del tipo pedido; ADMIN y GESTOR ven todos los
 * publicados del tipo, sin filtro de autor (#201); 503 si el Motor no responde.
 */
@WebMvcTest(ChallengePoolController.class)
@Import({SecurityConfig.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class ChallengePoolControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Catálogo del Motor, simulado. */
    @MockitoBean
    private MotorCatalogClient motorCatalog;

    /** Dueño de la cohorte, simulado. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Cohortes asignadas al docente, simuladas (F-05). */
    @MockitoBean
    private CourseCohortsClient courseCohorts;

    /** Cohorte de la URL. */
    private final UUID courseId = UUID.randomUUID();

    /** Profesor autenticado y autor de sus desafíos. */
    private final UUID professorId = UUID.randomUUID();

    /** Otro profesor, autor ajeno. */
    private final UUID otherProfessorId = UUID.randomUUID();

    /** Desafío práctico del profesor. */
    private final UUID practicalId = UUID.randomUUID();

    /** Desafío teórico del profesor. */
    private final UUID theoreticalId = UUID.randomUUID();

    @Test
    void professorSeesEveryAuthorOfTheAssignedCohort() throws Exception {
        UUID coTeacherId = UUID.randomUUID();
        UUID coTeacherChallenge = UUID.randomUUID();
        UUID otherCohort = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(courseCohorts.activeCohortIds(professorId)).thenReturn(java.util.Set.of(courseId));
        when(motorCatalog.fetchPublishedChallenges()).thenReturn(List.of(
                new MotorChallenge(practicalId, NodeType.PRACTICAL_CHALLENGE, "Bucles", "EASY", professorId,
                        courseId),
                new MotorChallenge(coTeacherChallenge, NodeType.PRACTICAL_CHALLENGE, "Punteros", "EASY",
                        coTeacherId, courseId),
                new MotorChallenge(UUID.randomUUID(), NodeType.PRACTICAL_CHALLENGE, "Otra cohorte", "EASY",
                        otherProfessorId, otherCohort),
                new MotorChallenge(theoreticalId, NodeType.THEORETICAL_CHALLENGE, "Tipos", "HARD",
                        coTeacherId, courseId)));

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].challenge_id").value(practicalId.toString()))
                .andExpect(jsonPath("$.data[0].course_cohort_id").value(courseId.toString()))
                .andExpect(jsonPath("$.data[0].can_edit_content").value(true))
                .andExpect(jsonPath("$.data[1].challenge_id").value(coTeacherChallenge.toString()))
                .andExpect(jsonPath("$.data[1].can_edit_content").value(false));
        verify(courseCohorts, org.mockito.Mockito.times(1)).activeCohortIds(professorId);
    }

    @Test
    void professorSeesOwnChallengeWithoutCohort() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(courseCohorts.activeCohortIds(professorId)).thenReturn(java.util.Set.of(courseId));
        when(motorCatalog.fetchPublishedChallenges()).thenReturn(List.of(
                new MotorChallenge(practicalId, NodeType.PRACTICAL_CHALLENGE, "Propio sin cohorte", "EASY",
                        professorId),
                new MotorChallenge(UUID.randomUUID(), NodeType.PRACTICAL_CHALLENGE, "Ajeno sin cohorte",
                        "EASY", otherProfessorId)));

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].challenge_id").value(practicalId.toString()))
                .andExpect(jsonPath("$.data[0].course_cohort_id").doesNotExist())
                .andExpect(jsonPath("$.data[0].can_edit_content").value(true));
    }

    @Test
    void professorDoesNotSeeAChallengeOfAnotherCohort() throws Exception {
        UUID otherCohort = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(courseCohorts.activeCohortIds(professorId)).thenReturn(java.util.Set.of(courseId));
        when(motorCatalog.fetchPublishedChallenges()).thenReturn(List.of(
                new MotorChallenge(practicalId, NodeType.PRACTICAL_CHALLENGE, "Otra cohorte", "EASY",
                        professorId, otherCohort)));

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void professorAssignedToTwoCohortsSeesBothToCopyFromTheOtherOne() throws Exception {
        UUID cohortB = UUID.randomUUID();
        UUID challengeOfB = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(courseCohorts.activeCohortIds(professorId)).thenReturn(java.util.Set.of(courseId, cohortB));
        when(motorCatalog.fetchPublishedChallenges()).thenReturn(List.of(
                new MotorChallenge(practicalId, NodeType.PRACTICAL_CHALLENGE, "De A", "EASY", otherProfessorId,
                        courseId),
                new MotorChallenge(challengeOfB, NodeType.PRACTICAL_CHALLENGE, "De B", "EASY", professorId,
                        cohortB)));

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].challenge_id").value(practicalId.toString()))
                .andExpect(jsonPath("$.data[1].challenge_id").value(challengeOfB.toString()));
    }

    @Test
    void professorDoesNotSeeTheChallengesOfACohortTheyAreNotAssignedTo() throws Exception {
        UUID foreignCohort = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(courseCohorts.activeCohortIds(professorId)).thenReturn(java.util.Set.of(courseId));
        when(motorCatalog.fetchPublishedChallenges()).thenReturn(List.of(
                new MotorChallenge(UUID.randomUUID(), NodeType.PRACTICAL_CHALLENGE, "Ajeno", "EASY",
                        otherProfessorId, foreignCohort)));

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void challengeWithoutCohortStillBehavesAsToday() throws Exception {
        // Motor viejo: sin course_cohort_id solo entra el desafío propio.
        UUID coTeacherId = UUID.randomUUID();
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(courseCohorts.activeCohortIds(professorId)).thenReturn(java.util.Set.of(courseId));
        when(motorCatalog.fetchPublishedChallenges()).thenReturn(List.of(
                new MotorChallenge(practicalId, NodeType.PRACTICAL_CHALLENGE, "Bucles", "EASY", professorId),
                new MotorChallenge(UUID.randomUUID(), NodeType.PRACTICAL_CHALLENGE, "Punteros", "EASY",
                        coTeacherId)));

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].challenge_id").value(practicalId.toString()));
    }

    @Test
    void theoreticalTypeReturnsOnlyTheoreticalChallenges() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(courseCohorts.activeCohortIds(professorId)).thenReturn(java.util.Set.of(courseId));
        when(motorCatalog.fetchPublishedChallenges()).thenReturn(List.of(
                new MotorChallenge(practicalId, NodeType.PRACTICAL_CHALLENGE, "Bucles", "EASY", professorId,
                        courseId),
                new MotorChallenge(theoreticalId, NodeType.THEORETICAL_CHALLENGE, "Tipos", "HARD", professorId,
                        courseId)));

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "THEORETICAL")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].challenge_id").value(theoreticalId.toString()))
                .andExpect(jsonPath("$.data[0].type").value("THEORETICAL"));
    }

    @Test
    void adminGetsEveryAuthorChallengesOfTheRequestedTypeWithoutAskingCourses() throws Exception {
        when(motorCatalog.fetchPublishedChallenges()).thenReturn(List.of(
                new MotorChallenge(practicalId, NodeType.PRACTICAL_CHALLENGE, "Bucles", "EASY", professorId,
                        UUID.randomUUID()),
                new MotorChallenge(theoreticalId, NodeType.THEORETICAL_CHALLENGE, "Tipos", "HARD",
                        otherProfessorId, UUID.randomUUID()),
                new MotorChallenge(UUID.randomUUID(), NodeType.PRACTICAL_CHALLENGE, "Ajeno", "EASY",
                        otherProfessorId)));

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.ADMIN, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].can_edit_content").value(true))
                .andExpect(jsonPath("$.data[1].can_edit_content").value(true));
        verify(courseCohorts, never()).activeCohortIds(professorId);
    }

    @Test
    void gestorSeesTheAssignedCohortAndItsOwnChallengesWithoutCohort() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(motorCatalog.fetchPublishedChallenges()).thenReturn(List.of(
                new MotorChallenge(practicalId, NodeType.PRACTICAL_CHALLENGE, "Bucles", "EASY",
                        otherProfessorId, courseId),
                new MotorChallenge(UUID.randomUUID(), NodeType.PRACTICAL_CHALLENGE, "Ajeno", "EASY",
                        otherProfessorId, UUID.randomUUID()),
                new MotorChallenge(theoreticalId, NodeType.THEORETICAL_CHALLENGE, "Propio sin cohorte", "HARD",
                        professorId)));
        when(courseCohorts.activeCohortIds(professorId)).thenReturn(java.util.Set.of(courseId));

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.GESTOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].challenge_id").value(practicalId.toString()))
                .andExpect(jsonPath("$.data[0].can_edit_content").value(false));
    }

    @Test
    void coursesUnavailableIsServiceUnavailable() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(courseCohorts.activeCohortIds(professorId))
                .thenThrow(new CohortsUnavailableException(new IllegalStateException("Courses caído")));

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("COURSES_COHORTS_UNAVAILABLE"));
    }

    @Test
    void thePoolReadsCoursesOnceEvenWithManyChallenges() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(courseCohorts.activeCohortIds(professorId)).thenReturn(java.util.Set.of(courseId));
        when(motorCatalog.fetchPublishedChallenges()).thenReturn(List.of(
                new MotorChallenge(practicalId, NodeType.PRACTICAL_CHALLENGE, "Uno", "EASY", professorId,
                        courseId),
                new MotorChallenge(UUID.randomUUID(), NodeType.PRACTICAL_CHALLENGE, "Dos", "EASY", professorId,
                        courseId),
                new MotorChallenge(UUID.randomUUID(), NodeType.PRACTICAL_CHALLENGE, "Tres", "EASY", professorId,
                        courseId)));

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3));

        verify(courseCohorts, org.mockito.Mockito.times(1)).activeCohortIds(professorId);
    }

    @Test
    void motorUnavailableIsServiceUnavailable() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(motorCatalog.fetchPublishedChallenges())
                .thenThrow(new MotorCatalogUnavailableException(new IllegalStateException("Motor caído")));

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void strangerIsForbidden() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden());
    }

    @Test
    void gestorNotAssignedToTheCohortIsForbidden() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.GESTOR, professorId)))
                .andExpect(status().isForbidden());
    }

    @Test
    void strangerProfessorGetsNotOwner() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("No eres dueño")));
    }

    @Test
    void studentIsForbidden() throws Exception {
        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "PRACTICAL")
                        .with(actingAs(Roles.STUDENT, professorId)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void anonymousIsUnauthorized() throws Exception {
        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool").param("type", "PRACTICAL"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void invalidTypeIsBadRequest() throws Exception {
        mvc.perform(get(API + "/courses/" + courseId + "/challenge-pool")
                        .param("type", "NONSENSE")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isBadRequest());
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
