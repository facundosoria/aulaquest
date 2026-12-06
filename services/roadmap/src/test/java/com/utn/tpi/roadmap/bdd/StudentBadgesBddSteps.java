package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.BadgeAwardEntity;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos HTTP de los escenarios BDD de insignias del alumno (HU-22, T-22.4).
 * Los otorgamientos se cargan directo en {@code badge_award}, sin el evaluador.
 */
public class StudentBadgesBddSteps {

    /** Prefijo privado expuesto por Roadmap. */
    private static final String API = "/api/roadmap";

    /** Contexto web con filtros y advice reales. */
    @Autowired
    private WebApplicationContext context;

    /** Matrículas. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Catálogo de insignias. */
    @Autowired
    private BadgeRepository badges;

    /** Insignias otorgadas. */
    @Autowired
    private BadgeAwardRepository awards;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;

    /** Curso aislado del escenario. */
    private UUID courseId;

    /** Alumno dueño de las insignias. */
    private UUID studentId;

    /** Insignia pendiente del escenario sin insignias. */
    private UUID pendingBadgeId;

    /** Respuesta de la consulta de insignias. */
    private ResultActions response;

    /** Prepara un curso y un alumno nuevos por escenario. */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        pendingBadgeId = null;
        response = null;
    }

    /**
     * Matricula al alumno y le otorga esa cantidad de insignias del curso.
     * @param count cantidad de insignias ganadas
     */
    @Dado("un alumno con {int} insignias ganadas en el curso")
    public void studentWithEarnedBadges(int count) {
        enroll();
        for (int i = 0; i < count; i++) {
            UUID badgeId = badge(BadgeCriterion.MIN_XP, 100 * (i + 1));
            awards.saveAndFlush(BadgeAwardEntity.builder()
                    .courseCohortId(courseId)
                    .studentId(studentId)
                    .badgeId(badgeId)
                    .awardedAt(Instant.now().minus(count - i, ChronoUnit.DAYS))
                    .build());
        }
    }

    /** Matricula al alumno sin otorgamientos y deja una insignia pendiente en el curso. */
    @Dado("un alumno inscripto sin insignias ganadas")
    public void studentWithoutBadges() {
        enroll();
        pendingBadgeId = badge(BadgeCriterion.MIN_XP, 500);
    }

    /**
     * El alumno pide sus propias insignias.
     * @throws Exception si falla el request
     */
    @Cuando("abre sus insignias")
    public void opensBadges() throws Exception {
        response = requestAs(studentId);
    }

    /**
     * Otro alumno pide las insignias del primero.
     * @throws Exception si falla el request
     */
    @Cuando("otro alumno consulta sus insignias")
    public void anotherStudentAsks() throws Exception {
        response = requestAs(UUID.randomUUID());
    }

    /**
     * Verifica las ganadas con su fecha.
     * @param count cantidad esperada
     * @throws Exception si falla la verificación
     */
    @Entonces("ve {int} insignias ganadas con su fecha")
    public void seesEarnedBadges(int count) throws Exception {
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.earned", hasSize(count)))
                .andExpect(jsonPath("$.data.earned[*].awarded_at", hasSize(count)))
                .andExpect(jsonPath("$.data.earned[0].awarded_at", notNullValue()));
    }

    /**
     * Verifica que no hay ganadas: el front muestra el estado vacío.
     * @throws Exception si falla la verificación
     */
    @Entonces("no ve insignias ganadas")
    public void seesNoEarnedBadges() throws Exception {
        response.andExpect(status().isOk()).andExpect(jsonPath("$.data.earned", hasSize(0)));
    }

    /**
     * Verifica que la insignia del curso aparece pendiente, con su criterio.
     * @throws Exception si falla la verificación
     */
    @Entonces("ve la insignia pendiente con su criterio")
    public void seesPendingBadge() throws Exception {
        String pending = "$.data.pending[?(@.badge_id == '" + pendingBadgeId + "')]";
        response.andExpect(jsonPath(pending + ".criterion").value("MIN_XP"))
                .andExpect(jsonPath(pending + ".criterion_value").value(500));
    }

    /**
     * Verifica el rechazo por insignias ajenas.
     * @throws Exception si falla la verificación
     */
    @Entonces("la consulta de insignias se rechaza con 403")
    public void rejectedWithForbidden() throws Exception {
        response.andExpect(status().isForbidden());
    }

    /**
     * Pide las insignias del alumno del escenario en nombre de un usuario.
     * @param userId alumno autenticado
     * @return la respuesta
     * @throws Exception si falla el request
     */
    private ResultActions requestAs(UUID userId) throws Exception {
        return mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/badges")
                .header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganization.ID.toString())
                .header("X-User-Id", userId.toString())
                .header("X-User-Roles", Roles.STUDENT));
    }

    /** Matricula al alumno del escenario. */
    private void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        studentCourses.save(state);
    }

    /**
     * Crea una insignia del profesor en el curso del escenario.
     * @param criterion criterio
     * @param value valor del criterio
     * @return id de la insignia
     */
    private UUID badge(BadgeCriterion criterion, int value) {
        BadgeEntity badge = new BadgeEntity();
        badge.setOrigin(BadgeOrigin.TEACHER);
        badge.setCourseCohortId(courseId);
        badge.setType(BadgeType.CROSS_CUTTING);
        badge.setName("Insignia-" + UUID.randomUUID());
        badge.setCriterion(criterion);
        badge.setCriterionValue(value);
        badge.setIconCode("generic_star");
        return badges.saveAndFlush(badge).getId();
    }
}
