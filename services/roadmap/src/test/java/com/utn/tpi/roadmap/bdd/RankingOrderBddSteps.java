package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.context.WebApplicationContext;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos HTTP de los escenarios BDD del ranking ordenado por XP o por notas
 * (HU-45, T-45.11). Sus hooks solo corren en los escenarios con el tag del feature.
 */
public class RankingOrderBddSteps {

    /** Tag del feature: limita los hooks a estos escenarios. */
    private static final String TAG = "@ranking_order";

    /** Contexto web con filtros y advice reales. */
    @Autowired
    private WebApplicationContext context;

    /** Roadmap principal del curso, dueño del ajuste. */
    @Autowired
    private RoadmapRepository roadmaps;

    /** Matrículas con su XP acumulado. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Ledger de XP con la nota de cada intento. */
    @Autowired
    private XpMovementRepository movements;

    /** Pertenencia de la cohorte controlable, sin red. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;

    /** Cohorte aislada del escenario. */
    private UUID courseId;

    /** Roadmap principal del escenario. */
    private UUID roadmapId;

    /** Alumnos del escenario, por su alias en el Gherkin. */
    private final Map<String, UUID> studentsByAlias = new HashMap<>();

    /** Respuesta del ranking. */
    private ResultActions response;

    /** Prepara una cohorte nueva por escenario. */
    @Before(TAG)
    public void setUp() {
        mvc = RankingBddHttp.mvc(context);
        courseId = UUID.randomUUID();
        studentsByAlias.clear();
        response = null;
        ownership.setOwner(true);
    }

    /**
     * Crea el roadmap principal del curso con el ajuste de orden dado.
     * @param order XP o SCORE
     */
    @Dado("un curso cuyo roadmap principal ordena el ranking por {string}")
    public void primaryRoadmapWithOrder(String order) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseId);
        roadmap.setName("Principal");
        roadmap.setPrimary(true);
        roadmap.setRankingOrder(RankingOrder.valueOf(order));
        roadmapId = roadmaps.saveAndFlush(roadmap).getId();
    }

    /**
     * Matricula a un alumno con un desafío rendido y su nota.
     * @param alias nombre del alumno en el escenario
     * @param xp XP de la cohorte del alumno
     * @param score nota del intento
     */
    @Dado("el alumno {string} con {int} XP y una nota de {int}")
    public void studentWithScore(String alias, int xp, int score) {
        movements.saveAndFlush(XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(courseId)
                .roadmapId(roadmapId)
                .studentId(enroll(alias, xp))
                .challengeId(UUID.randomUUID())
                .xp(xp)
                .score(score)
                .countedInCourse(true)
                .build());
    }

    /**
     * Matricula a un alumno que no tiene ninguna nota.
     * @param alias nombre del alumno en el escenario
     * @param xp XP de la cohorte del alumno
     */
    @Dado("el alumno {string} con {int} XP y sin notas")
    public void studentWithoutScore(String alias, int xp) {
        enroll(alias, xp);
    }

    /**
     * El profesor dueño pide el ranking del curso.
     * @throws Exception si falla el request
     */
    @Cuando("el profesor dueño pide el ranking del curso")
    public void ownerOpensRanking() throws Exception {
        response = RankingBddHttp.ranking(mvc, courseId, Roles.COURSE_PROFESSOR, UUID.randomUUID())
                .andExpect(status().isOk());
    }

    /**
     * El profesor cambia el ajuste con el PATCH del roadmap que informa el ranking.
     * @param order XP o SCORE
     * @throws Exception si falla el request
     */
    @Cuando("el profesor cambia el orden del ranking a {string}")
    public void ownerChangesOrder(String order) throws Exception {
        mvc.perform(patch("/api/roadmap/roadmaps/" + roadmapId)
                        .header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganization.ID.toString())
                        .header("X-User-Id", UUID.randomUUID().toString())
                        .header("X-User-Roles", Roles.COURSE_PROFESSOR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ranking_order\":\"" + order + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ranking_order").value(order));
    }

    /**
     * El ranking ordena a dos alumnos en este orden.
     * @param first alumno del puesto 1
     * @param second alumno del puesto 2
     * @throws Exception si falla la verificación
     */
    @Entonces("el ranking del curso queda así: {string}, {string}")
    public void rankingOfTwoIsOrdered(String first, String second) throws Exception {
        rankingIsOrdered(first, second);
    }

    /**
     * El ranking ordena a tres alumnos en este orden.
     * @param first alumno del puesto 1
     * @param second alumno del puesto 2
     * @param third alumno del puesto 3
     * @throws Exception si falla la verificación
     */
    @Entonces("el ranking del curso queda así: {string}, {string}, {string}")
    public void rankingOfThreeIsOrdered(String first, String second, String third) throws Exception {
        rankingIsOrdered(first, second, third);
    }

    private void rankingIsOrdered(String... aliases) throws Exception {
        response.andExpect(jsonPath("$.data.rows[*].student_id",
                contains(Arrays.stream(aliases).map(alias -> student(alias).toString()).toArray())));
    }

    /**
     * La respuesta informa el ajuste y el roadmap que lo guarda.
     * @param order XP o SCORE
     * @throws Exception si falla la verificación
     */
    @Entonces("el ranking del curso informa el orden {string}")
    public void rankingReportsOrder(String order) throws Exception {
        response.andExpect(jsonPath("$.data.ranking_order").value(order))
                .andExpect(jsonPath("$.data.roadmap_id").value(roadmapId.toString()));
    }

    /**
     * La fila del alumno no tiene promedio de notas (null, nunca 0).
     * @param alias nombre del alumno en el escenario
     * @throws Exception si falla la verificación
     */
    @Entonces("el alumno {string} figura sin promedio de notas")
    public void studentHasNoAverage(String alias) throws Exception {
        response.andExpect(jsonPath("$.data.rows[?(@.student_id == '" + student(alias) + "')].stats.avg_score",
                contains((Object) null)));
    }

    private UUID enroll(String alias, int xp) {
        StudentCourseEntity enrollment = studentCourses.save(RankingBddHttp.enrollment(courseId, xp));
        studentsByAlias.put(alias, enrollment.getStudentId());
        return enrollment.getStudentId();
    }

    private UUID student(String alias) {
        UUID student = studentsByAlias.get(alias);
        assertNotNull(student, "el escenario no define al alumno \"" + alias + "\"");
        return student;
    }
}
