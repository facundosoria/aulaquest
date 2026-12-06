package com.utn.tpi.roadmap.bdd;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseGroupsClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.context.WebApplicationContext;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos HTTP de los escenarios BDD que fijan que el ranking de la cohorte no
 * depende de las comisiones (HU-45, T-45.5). Sus hooks solo corren en los
 * escenarios con el tag del feature.
 */
public class RankingCohortBddSteps {

    /** Tag del feature: limita los hooks a estos escenarios. */
    private static final String TAG = "@ranking_cohort_groups";

    /** Valor de role en la vista identificada del profesor. */
    private static final String STAFF_VIEW = "STAFF";

    /** Valor de role en la vista del alumno. */
    private static final String STUDENT_VIEW = "STUDENT";

    /** Contexto web con filtros y advice reales. */
    @Autowired
    private WebApplicationContext context;

    /** Matrículas con su XP acumulado. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Pertenencia de la cohorte controlable, sin red. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Doble de las comisiones de Courses; solo existe con mode=stub. */
    @Autowired
    private ObjectProvider<InMemoryCourseGroupsClient> groups;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;

    /** Cohorte aislada del escenario. */
    private UUID courseId;

    /** Alumnos del escenario, por su alias en el Gherkin. */
    private final Map<String, UUID> studentsByAlias = new HashMap<>();

    /** Comisiones del escenario, por nombre. */
    private final Map<String, CourseGroup> groupsByName = new HashMap<>();

    /** Alumno que consulta, si el escenario es de alumno. */
    private UUID viewer;

    /** Respuesta del endpoint. */
    private ResultActions response;

    /** Ranking de la consulta anterior, para comparar un antes y un después. */
    private Object previousRanking;

    /** Prepara una cohorte nueva por escenario. */
    @Before(TAG)
    public void setUp() {
        mvc = RankingBddHttp.mvc(context);
        courseId = UUID.randomUUID();
        studentsByAlias.clear();
        groupsByName.clear();
        viewer = null;
        response = null;
        previousRanking = null;
    }

    /** Vacía el doble de comisiones para el escenario siguiente. */
    @After(TAG)
    public void resetGroups() {
        courses().reset();
    }

    /**
     * Matricula a un alumno que pertenece a dos comisiones.
     * @param alias nombre del alumno en el escenario
     * @param xp XP de la cohorte del alumno
     * @param first primera comisión
     * @param second segunda comisión
     */
    @Dado("(una cohorte con )el alumno {string} de {int} XP en las comisiones {string} y {string}")
    public void studentInTwoGroups(String alias, int xp, String first, String second) {
        courses().assign(courseId, enroll(alias, xp), group(first), group(second));
    }

    /**
     * Matricula a un alumno que pertenece a una comisión.
     * @param alias nombre del alumno en el escenario
     * @param xp XP de la cohorte del alumno
     * @param name comisión
     */
    @Dado("(una cohorte con )el alumno {string} de {int} XP en la comisión {string}")
    public void studentInOneGroup(String alias, int xp, String name) {
        courses().assign(courseId, enroll(alias, xp), group(name));
    }

    /**
     * Matricula a un alumno que no pertenece a ninguna comisión.
     * @param alias nombre del alumno en el escenario
     * @param xp XP de la cohorte del alumno
     */
    @Dado("(una cohorte con )el alumno {string} de {int} XP sin comisión")
    public void studentWithoutGroup(String alias, int xp) {
        enroll(alias, xp);
    }

    /** Courses deja de responder las comisiones. */
    @Dado("las comisiones de Courses no responden")
    public void coursesIsDown() {
        courses().setUnavailable(true);
    }

    /**
     * El alumno deja todas sus comisiones menos una.
     * @param alias nombre del alumno en el escenario
     * @param name comisión en la que queda
     */
    @Cuando("el alumno {string} queda solo en la comisión {string}")
    public void studentKeepsOneGroup(String alias, String name) {
        courses().assign(courseId, student(alias), group(name));
    }

    /**
     * El profesor dueño consulta el ranking; guarda la consulta anterior.
     * @throws Exception si falla el request
     */
    @Cuando("el profesor dueño consulta el ranking de la cohorte")
    public void ownerOpensRanking() throws Exception {
        if (response != null && viewer == null) {
            previousRanking = ranking();
        }
        ownership.setOwner(true);
        viewer = null;
        response = RankingBddHttp.ranking(mvc, courseId, Roles.COURSE_PROFESSOR, UUID.randomUUID());
    }

    /**
     * El profesor dueño consulta el ranking filtrando por una comisión.
     * @param groupName nombre de la comisión
     * @throws Exception si falla el request
     */
    @Cuando("el profesor dueño consulta el ranking de la cohorte filtrando por la comisión {string}")
    public void ownerOpensRankingWithGroup(String groupName) throws Exception {
        if (response != null && viewer == null) {
            previousRanking = ranking();
        }
        ownership.setOwner(true);
        viewer = null;
        CourseGroup targetGroup = group(groupName);
        response = RankingBddHttp.ranking(mvc, courseId, Roles.COURSE_PROFESSOR, UUID.randomUUID(), targetGroup.id());
    }

    /**
     * Un alumno de la cohorte consulta el ranking.
     * @param alias nombre del alumno en el escenario
     * @throws Exception si falla el request
     */
    @Cuando("el alumno {string} consulta el ranking de la cohorte")
    public void studentOpensRanking(String alias) throws Exception {
        viewer = student(alias);
        response = RankingBddHttp.ranking(mvc, courseId, Roles.STUDENT, viewer);
    }

    /**
     * Un alumno de la cohorte consulta el ranking filtrando por su comisión.
     * @param alias nombre del alumno en el escenario
     * @param groupName nombre de la comisión
     * @throws Exception si falla el request
     */
    @Cuando("el alumno {string} consulta el ranking de la cohorte filtrando por su comisión {string}")
    public void studentOpensRankingWithGroup(String alias, String groupName) throws Exception {
        viewer = student(alias);
        CourseGroup targetGroup = group(groupName);
        response = RankingBddHttp.ranking(mvc, courseId, Roles.STUDENT, viewer, targetGroup.id());
    }

    /**
     * El ranking del profesor trae una fila por alumno de la cohorte.
     * @param rows cantidad de filas esperada
     * @throws Exception si falla la verificación
     */
    @Entonces("el ranking de la cohorte tiene {int} filas")
    public void rankingHasRows(int rows) throws Exception {
        staffView().andExpect(jsonPath("$.data.rows", hasSize(rows)))
                .andExpect(jsonPath("$.data.total_enrolled").value(rows));
    }

    /**
     * El alumno tiene una única fila en la vista del profesor.
     * @param alias nombre del alumno en el escenario
     * @param position puesto esperado
     * @param xp XP de la cohorte esperada
     * @throws Exception si falla la lectura de la respuesta
     */
    @Entonces("el alumno {string} aparece una sola vez, en el puesto {int} con {int} XP")
    public void studentAppearsOnce(String alias, int position, int xp) throws Exception {
        String body = staffView().andReturn().getResponse().getContentAsString();
        String own = "$.data.rows[?(@.student_id == '" + student(alias) + "')]";
        assertEquals(List.of(position), JsonPath.<List<Integer>>read(body, own + ".position"));
        assertEquals(List.of(xp), JsonPath.<List<Integer>>read(body, own + ".xp_total"));
    }

    /**
     * El ranking ordena a toda la cohorte por XP, sin separar por comisión.
     * @param first alumno del puesto 1
     * @param second alumno del puesto 2
     * @param third alumno del puesto 3
     * @throws Exception si falla la verificación
     */
    @Entonces("el ranking de la cohorte ordena así: {string}, {string} y {string}")
    public void rankingIsOrdered(String first, String second, String third) throws Exception {
        staffView().andExpect(jsonPath("$.data.rows[*].student_id", contains(
                        student(first).toString(), student(second).toString(), student(third).toString())))
                .andExpect(jsonPath("$.data.rows[*].position", contains(1, 2, 3)));
    }

    /**
     * La consulta devuelve exactamente el mismo ranking que la anterior.
     * @throws Exception si falla la lectura de la respuesta
     */
    @Entonces("el ranking de la cohorte es el mismo que en la consulta anterior")
    public void rankingIsUnchanged() throws Exception {
        assertNotNull(previousRanking, "el escenario no consultó el ranking antes del cambio");
        assertEquals(previousRanking, ranking());
    }

    /**
     * La fila propia del alumno, con su puesto y su XP de la cohorte.
     * @param position puesto esperado
     * @param total inscriptos de la cohorte
     * @param xp XP esperada
     * @throws Exception si falla la verificación
     */
    @Entonces("su fila está en el puesto {int} de {int} con {int} XP")
    public void ownRow(int position, int total, int xp) throws Exception {
        studentView().andExpect(jsonPath("$.data.me.position").value(position))
                .andExpect(jsonPath("$.data.me.xp_total").value(xp))
                .andExpect(jsonPath("$.data.total_enrolled").value(total));
    }

    /**
     * La lista del alumno trae su fila identificada una sola vez.
     * @throws Exception si falla la lectura de la respuesta
     */
    @Entonces("su fila aparece una sola vez en la lista")
    public void ownRowAppearsOnceInTheList() throws Exception {
        String body = studentView().andReturn().getResponse().getContentAsString();
        List<String> identified = JsonPath.read(body, "$.data.list[*].student_id");
        assertEquals(1L, identified.stream().filter(viewer.toString()::equals).count());
    }

    private ResultActions staffView() throws Exception {
        return response.andExpect(status().isOk()).andExpect(jsonPath("$.data.role").value(STAFF_VIEW));
    }

    private ResultActions studentView() throws Exception {
        return response.andExpect(status().isOk()).andExpect(jsonPath("$.data.role").value(STUDENT_VIEW));
    }

    private Object ranking() throws Exception {
        Map<String, Object> data = new HashMap<>(
                JsonPath.read(staffView().andReturn().getResponse().getContentAsString(), "$.data"));
        data.remove("generated_at");
        return data;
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

    private CourseGroup group(String name) {
        return groupsByName.computeIfAbsent(name, key -> new CourseGroup(UUID.randomUUID(), key));
    }

    private InMemoryCourseGroupsClient courses() {
        InMemoryCourseGroupsClient client = groups.getIfAvailable();
        assertNotNull(client, "estos escenarios necesitan app.clients.course-groups.mode=stub");
        return client;
    }
}
