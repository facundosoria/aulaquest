package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.BadgeAwardEntity;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.entities.CourseBadgeExclusionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.CourseBadgeExclusionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-22, T-22.1: {@code GET .../students/{studentId}/badges}. Las insignias del
 * sistema son globales y otros tests también las crean, así que las pendientes
 * se verifican por id y no por cantidad.
 */
@SpringBootTest
@Import(StudentBadgesTest.FixedOwnershipConfig.class)
class StudentBadgesTest {

    private static final String API = "/api/roadmap";

    /** Doble fijo de dueño de cohorte (T-22.1, hallazgo 2), por defecto dueño. */
    @TestConfiguration
    static class FixedOwnershipConfig {

        /** @return el doble fijo, primario sobre el cliente HTTP real */
        @Bean
        @Primary
        CohortOwnershipClient fixedOwnership() {
            return new FixedOwnershipClient();
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private BadgeRepository badges;

    @Autowired
    private BadgeAwardRepository awards;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CourseBadgeExclusionRepository exclusions;

    @Autowired
    private CohortOwnershipClient ownership;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ((FixedOwnershipClient) ownership).setOwner(true);
    }

    /** Escenario 1 (CA1): un alumno con 2 insignias las ve con su fecha. */
    @Test
    void studentWithTwoBadgesSeesBothWithTheirDate() throws Exception {
        enroll(student, true);
        Instant first = Instant.now().minus(2, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        Instant second = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        UUID teacherBadge = teacherBadge(course, "Constante", BadgeCriterion.MIN_XP, 500);
        UUID systemBadge = systemBadge("Primeros pasos");
        award(student, teacherBadge, first);
        award(student, systemBadge, second);

        String body = badgesOf(student, Roles.STUDENT, student);

        assertEquals(List.of(systemBadge.toString(), teacherBadge.toString()),
                JsonPath.read(body, "$.data.earned[*].badge_id"));
        assertEquals(second, Instant.parse(JsonPath.read(body, "$.data.earned[0].awarded_at")));
        assertEquals(first, Instant.parse(JsonPath.read(body, "$.data.earned[1].awarded_at")));
        List<String> pending = JsonPath.read(body, "$.data.pending[*].badge_id");
        assertFalse(pending.contains(teacherBadge.toString()));
        assertFalse(pending.contains(systemBadge.toString()));
    }

    /** Escenario 2 (CA3): sin insignias, la lista de ganadas viene vacía. */
    @Test
    void studentWithoutBadgesGetsAnEmptyEarnedList() throws Exception {
        enroll(student, true);
        UUID teacherBadge = teacherBadge(course, "Explorador", BadgeCriterion.OPTIONAL_NODE_COMPLETED, null);

        String body = badgesOf(student, Roles.STUDENT, student);

        assertEquals(List.of(), JsonPath.read(body, "$.data.earned"));
        List<String> pending = JsonPath.read(body, "$.data.pending[*].badge_id");
        assertTrue(pending.contains(teacherBadge.toString()));
    }

    /** Escenario 3: otro alumno no puede ver las insignias del primero. */
    @Test
    void anotherStudentCannotSeeTheBadges() throws Exception {
        enroll(student, true);

        mvc.perform(get(url(student)).with(actingAs(Roles.STUDENT, UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    /** CA2: las pendientes traen su criterio y su valor. */
    @Test
    void pendingBadgeComesWithItsCriterion() throws Exception {
        enroll(student, true);
        UUID teacherBadge = teacherBadge(course, "Medio millar", BadgeCriterion.MIN_XP, 500);

        mvc.perform(get(url(student)).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pending[?(@.badge_id == '" + teacherBadge + "')].criterion")
                        .value("MIN_XP"))
                .andExpect(jsonPath("$.data.pending[?(@.badge_id == '" + teacherBadge + "')].criterion_value")
                        .value(500))
                .andExpect(jsonPath("$.data.pending[?(@.badge_id == '" + teacherBadge + "')].icon_code")
                        .value("generic_star"));
    }

    @Test
    void badgesOfAnotherCohortAreNotListed() throws Exception {
        enroll(student, true);
        UUID otherCourseBadge = teacherBadge(UUID.randomUUID(), "De otro curso", BadgeCriterion.MIN_XP, 100);

        String body = badgesOf(student, Roles.STUDENT, student);

        List<String> pending = JsonPath.read(body, "$.data.pending[*].badge_id");
        assertFalse(pending.contains(otherCourseBadge.toString()));
    }

    @Test
    void softDeletedBadgeIsNotListed() throws Exception {
        enroll(student, true);
        UUID deleted = teacherBadge(course, "Dada de baja", BadgeCriterion.MIN_XP, 100);
        BadgeEntity entity = badges.findById(deleted).orElseThrow();
        entity.softDelete();
        badges.saveAndFlush(entity);

        String body = badgesOf(student, Roles.STUDENT, student);

        List<String> pending = JsonPath.read(body, "$.data.pending[*].badge_id");
        assertFalse(pending.contains(deleted.toString()));
    }

    /** Una insignia del sistema que el profesor apagó en el curso deja de ser pendiente para el alumno. */
    @Test
    void hiddenSystemBadgeIsNotPendingForTheStudent() throws Exception {
        enroll(student, true);
        UUID hidden = systemBadge("Apagada");
        UUID visible = systemBadge("Visible");
        hide(course, hidden);

        List<String> pending = JsonPath.read(badgesOf(student, Roles.STUDENT, student), "$.data.pending[*].badge_id");

        assertFalse(pending.contains(hidden.toString()));
        assertTrue(pending.contains(visible.toString()));
    }

    /** Apagada en el curso, la que el alumno ya ganó se conserva entre las ganadas, con su fecha (DEC-005). */
    @Test
    void hiddenSystemBadgeAlreadyEarnedIsKept() throws Exception {
        enroll(student, true);
        Instant when = Instant.now().minus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        UUID earned = systemBadge("Ganada y apagada");
        award(student, earned, when);
        hide(course, earned);

        String body = badgesOf(student, Roles.STUDENT, student);

        List<String> earnedIds = JsonPath.read(body, "$.data.earned[*].badge_id");
        assertTrue(earnedIds.contains(earned.toString()));
        List<String> pending = JsonPath.read(body, "$.data.pending[*].badge_id");
        assertFalse(pending.contains(earned.toString()));
    }

    /** Apagar en un curso no afecta a otro: el alumno de la otra cohorte la sigue viendo pendiente. */
    @Test
    void hidingInOneCourseDoesNotAffectAnotherOne() throws Exception {
        enroll(student, true);
        UUID badge = systemBadge("Solo en otro curso");
        hide(UUID.randomUUID(), badge);

        List<String> pending = JsonPath.read(badgesOf(student, Roles.STUDENT, student), "$.data.pending[*].badge_id");

        assertTrue(pending.contains(badge.toString()));
    }

    /**
     * HU-20, T-30.2: dar de baja la insignia no borra lo ya otorgado (DEC-005):
     * el alumno que la ganó la sigue viendo en ganadas, con su fecha.
     */
    @Test
    void alreadyEarnedBadgeSurvivesTheSoftDeleteOfTheBadge() throws Exception {
        enroll(student, true);
        Instant when = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        UUID earned = teacherBadge(course, "Ganada hace tiempo", BadgeCriterion.MIN_XP, 100);
        award(student, earned, when);
        BadgeEntity entity = badges.findById(earned).orElseThrow();
        entity.softDelete();
        badges.saveAndFlush(entity);

        String body = badgesOf(student, Roles.STUDENT, student);

        List<String> earnedIds = JsonPath.read(body, "$.data.earned[*].badge_id");
        assertTrue(earnedIds.contains(earned.toString()));
        assertEquals(when, Instant.parse(JsonPath.read(body, "$.data.earned[0].awarded_at")));
        List<String> pending = JsonPath.read(body, "$.data.pending[*].badge_id");
        assertFalse(pending.contains(earned.toString()));
    }

    @Test
    void studentNotEnrolledGetsForbidden() throws Exception {
        mvc.perform(get(url(student)).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isForbidden());
    }

    @Test
    void inactiveEnrollmentGetsForbidden() throws Exception {
        enroll(student, false);

        mvc.perform(get(url(student)).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerProfessorCanSeeTheBadgesOfAStudent() throws Exception {
        enroll(student, true);
        UUID teacherBadge = teacherBadge(course, "Visible", BadgeCriterion.MIN_XP, 100);
        award(student, teacherBadge, Instant.now());

        mvc.perform(get(url(student)).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.earned[0].badge_id").value(teacherBadge.toString()));
    }

    /** T-22.1, hallazgo 2: un profesor ajeno al curso no ve las insignias del alumno. */
    @Test
    void foreignProfessorCannotSeeTheBadgesOfAStudent() throws Exception {
        enroll(student, true);
        ((FixedOwnershipClient) ownership).setOwner(false);

        mvc.perform(get(url(student)).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    /** Un usuario sin permiso de alumno no puede leer sus propias insignias. */
    @Test
    void selfWithoutStudentPermissionIsForbidden() throws Exception {
        enroll(student, true);

        mvc.perform(get(url(student)).with(actingAs("UNKNOWN", student)))
                .andExpect(status().isForbidden());
    }

    /** Un GESTOR ve las insignias de un alumno de cualquier cohorte, como ADMIN. */
    @Test
    void gestorCanSeeTheBadgesOfAStudentInAForeignCohort() throws Exception {
        enroll(student, true);
        ((FixedOwnershipClient) ownership).setOwner(false);

        mvc.perform(get(url(student)).with(actingAs(Roles.GESTOR, UUID.randomUUID())))
                .andExpect(status().isOk());
    }

    private String badgesOf(UUID studentId, String role, UUID userId) throws Exception {
        return mvc.perform(get(url(studentId)).with(actingAs(role, userId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String url(UUID studentId) {
        return API + "/courses/" + course + "/students/" + studentId + "/badges";
    }

    private void enroll(UUID studentId, boolean active) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(active);
        studentCourses.save(state);
    }

    private UUID teacherBadge(UUID courseCohortId, String name, BadgeCriterion criterion, Integer value) {
        BadgeEntity badge = newBadge(BadgeOrigin.TEACHER, courseCohortId, name + "-" + UUID.randomUUID());
        badge.setCriterion(criterion);
        badge.setCriterionValue(value);
        return badges.saveAndFlush(badge).getId();
    }

    private UUID systemBadge(String name) {
        return badges.saveAndFlush(newBadge(BadgeOrigin.SYSTEM, null, name + "-" + UUID.randomUUID())).getId();
    }

    private static BadgeEntity newBadge(BadgeOrigin origin, UUID courseCohortId, String name) {
        BadgeEntity badge = new BadgeEntity();
        badge.setOrigin(origin);
        badge.setCourseCohortId(courseCohortId);
        badge.setType(BadgeType.CROSS_CUTTING);
        badge.setName(name);
        badge.setIconCode("generic_star");
        return badge;
    }

    private void hide(UUID courseCohortId, UUID badgeId) {
        exclusions.saveAndFlush(CourseBadgeExclusionEntity.builder()
                .courseCohortId(courseCohortId).badgeId(badgeId).createdAt(Instant.now()).build());
    }

    private void award(UUID studentId, UUID badgeId, Instant awardedAt) {
        awards.saveAndFlush(BadgeAwardEntity.builder()
                .courseCohortId(course)
                .studentId(studentId)
                .badgeId(badgeId)
                .awardedAt(awardedAt)
                .build());
    }

    /** Headers que inyecta el Gateway. */
    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            return request;
        };
    }
}
