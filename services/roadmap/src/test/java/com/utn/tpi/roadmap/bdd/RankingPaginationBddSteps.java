package com.utn.tpi.roadmap.bdd;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.users.InMemoryUserProfilesClient;
import com.utn.tpi.roadmap.clients.users.UserProfile;
import com.utn.tpi.roadmap.common.security.Roles;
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
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Pasos HTTP de los escenarios BDD de la paginación del ranking. */
public class RankingPaginationBddSteps {

    /** Etiqueta de la feature: acota los hooks a estos escenarios. */
    private static final String TAG = "@ranking-pagination";

    /** XP que separa a dos puestos consecutivos: sin empates, el puesto es el índice más uno. */
    private static final int XP_STEP = 100;

    /** Contexto web con filtros y advice reales. */
    @Autowired
    private WebApplicationContext context;

    /** Matrículas con su XP acumulado. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Pertenencia de la cohorte controlable, sin red. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Doble de los perfiles de Users. */
    @Autowired
    private ObjectProvider<InMemoryUserProfilesClient> users;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;

    /** Cohorte aislada del escenario. */
    private UUID courseId;

    /** Alumnos de la cohorte, del puesto 1 en adelante. */
    private final List<UUID> studentsByPosition = new ArrayList<>();

    /** Alumno que consulta, si el escenario es de alumno. */
    private UUID viewer;

    /** Cuerpo de la última respuesta. */
    private String body;

    /** Estado HTTP de la última respuesta. */
    private int httpStatus;

    /** Prepara una cohorte nueva por escenario. */
    @Before(TAG)
    public void setUp() {
        mvc = RankingBddHttp.mvc(context);
        courseId = UUID.randomUUID();
        studentsByPosition.clear();
        viewer = null;
        ownership.setOwner(true);
    }

    /** Deja el doble de Users limpio para el escenario siguiente. */
    @After(TAG)
    public void resetUsers() {
        users.ifAvailable(InMemoryUserProfilesClient::reset);
    }

    /**
     * Matricula alumnos con XP distinto: el primero de la lista queda puesto 1.
     * @param amount cantidad de inscriptos
     */
    @Dado("una cohorte de {int} alumnos para paginar el ranking")
    public void cohortWithStudents(int amount) {
        for (int position = 1; position <= amount; position++) {
            studentsByPosition.add(studentCourses.save(
                    RankingBddHttp.enrollment(courseId, (long) (amount - position + 1) * XP_STEP)).getStudentId());
        }
    }

    /**
     * Users conoce el perfil del alumno de un puesto.
     * @param position puesto del alumno
     * @param firstNames nombres en Users
     * @param lastNames apellidos en Users
     */
    @Dado("Users conoce al alumno del puesto {int} para paginar como {string} {string}")
    public void usersKnowsTheStudent(int position, String firstNames, String lastNames) {
        users.getObject().register(new UserProfile(studentsByPosition.get(position - 1), firstNames, lastNames,
                "L" + position, null));
    }

    /**
     * El profesor dueño pide el ranking sin ningún parámetro de página.
     * @throws Exception si falla el request
     */
    @Cuando("el profesor dueño pide el ranking sin parámetros de página")
    public void ownerAsksWithoutParams() throws Exception {
        staff(Map.of());
    }

    /**
     * El profesor dueño pide una página.
     * @param page página desde 0
     * @param size filas por página
     * @throws Exception si falla el request
     */
    @Cuando("el profesor dueño pide la página {int} de tamaño {int}")
    public void ownerAsksPage(int page, int size) throws Exception {
        staff(Map.of("page", String.valueOf(page), "size", String.valueOf(size)));
    }

    /**
     * El profesor dueño busca por texto.
     * @param text texto buscado
     * @throws Exception si falla el request
     */
    @Cuando("el profesor dueño busca {string}")
    public void ownerSearches(String text) throws Exception {
        staff(Map.of("q", text));
    }

    /**
     * El profesor dueño pide un orden.
     * @param sort campo y sentido
     * @param size filas por página
     * @throws Exception si falla el request
     */
    @Cuando("el profesor dueño pide ordenar por {string} con tamaño {int}")
    public void ownerSorts(String sort, int size) throws Exception {
        staff(Map.of("sort", sort, "size", String.valueOf(size)));
    }

    /**
     * El profesor dueño pide un tamaño de página.
     * @param size filas por página
     * @throws Exception si falla el request
     */
    @Cuando("el profesor dueño pide el tamaño {int}")
    public void ownerAsksSize(int size) throws Exception {
        staff(Map.of("size", String.valueOf(size)));
    }

    /**
     * Un alumno pide una página de la lista anónima.
     * @param position puesto del alumno que consulta
     * @param page página desde 0
     * @param size filas por página
     * @throws Exception si falla el request
     */
    @Cuando("el alumno del puesto {int} pide la página {int} de tamaño {int}")
    public void studentAsksPage(int position, int page, int size) throws Exception {
        viewer = studentsByPosition.get(position - 1);
        call(Roles.STUDENT, viewer, Map.of("page", String.valueOf(page), "size", String.valueOf(size)));
    }

    /**
     * La respuesta trae todas las filas y ningún metadato de página.
     * @param amount cantidad de filas esperada
     */
    @Entonces("recibe las {int} filas y ningún metadato de página")
    public void fullResponse(int amount) {
        assertEquals(200, httpStatus);
        assertEquals(amount, rows("$.data.rows[*]").size());
        for (String field : List.of("page", "size", "total_elements", "total_pages")) {
            assertFalse(body.contains("\"" + field + "\""), "no debería traer " + field);
        }
        assertFalse(body.contains("\"cut\""), "no debería traer cut");
        assertFalse(body.contains("\"gap_before\""), "no debería traer gap_before");
    }

    /**
     * Las filas son las de un rango de puestos.
     * @param from primer puesto
     * @param to último puesto
     */
    @Entonces("recibe los puestos {int} a {int}")
    public void receivesPositions(int from, int to) {
        assertEquals(200, httpStatus);
        List<Integer> expected = new ArrayList<>();
        for (int position = from; position <= to; position++) {
            expected.add(position);
        }
        assertEquals(expected, positions());
    }

    /**
     * Las filas son exactamente estos tres puestos, en este orden.
     * @param first primer puesto
     * @param second segundo puesto
     * @param third tercer puesto
     */
    @Entonces("recibe los puestos {int}, {int} y {int}")
    public void receivesThreePositions(int first, int second, int third) {
        assertEquals(200, httpStatus);
        assertEquals(List.of(first, second, third), positions());
    }

    /**
     * Totales del conjunto filtrado, independientes de la página.
     * @param total filas del conjunto filtrado
     * @param pages páginas
     * @param enrolled inscriptos de la cohorte
     * @throws Exception si falla la verificación
     */
    @Entonces("el total filtrado es {int} en {int} páginas y los inscriptos siguen siendo {int}")
    public void totals(int total, int pages, int enrolled) throws Exception {
        assertEquals(total, (int) JsonPath.read(body, "$.data.total_elements"));
        assertEquals(pages, (int) JsonPath.read(body, "$.data.total_pages"));
        assertEquals(enrolled, (int) JsonPath.read(body, "$.data.total_enrolled"));
    }

    /**
     * Los cortes de la página son los de la cohorte entera.
     * @throws Exception si falla el request de referencia
     */
    @Entonces("los cortes son los de toda la cohorte")
    public void cutoffsOfTheWholeCohort() throws Exception {
        String full = fullStaffBody();
        assertEquals((Object) JsonPath.read(full, "$.data.cutoffs"), JsonPath.read(body, "$.data.cutoffs"));
        assertEquals((Object) JsonPath.read(full, "$.data.course_average"), JsonPath.read(body, "$.data.course_average"));
    }

    /**
     * Puesto, percentil y zona de cada fila coinciden con los del ranking sin paginar.
     * @throws Exception si falla el request de referencia
     */
    @Entonces("la zona de cada fila es la del ranking completo")
    public void standingsOfTheWholeCohort() throws Exception {
        String full = fullStaffBody();
        for (int position : positions()) {
            String row = "$.data.rows[?(@.position==" + position + ")]";
            assertEquals((Object) JsonPath.read(full, row + ".zone"), JsonPath.read(body, row + ".zone"));
            assertEquals((Object) JsonPath.read(full, row + ".percentile"), JsonPath.read(body, row + ".percentile"));
        }
    }

    /**
     * Página vacía con los totales.
     * @param total filas del conjunto filtrado
     * @param pages páginas
     * @throws Exception si falla la verificación
     */
    @Entonces("no recibe filas y el total filtrado es {int} en {int} páginas")
    public void emptyPage(int total, int pages) throws Exception {
        assertEquals(200, httpStatus);
        assertEquals(0, rows("$.data.rows[*]").size());
        assertEquals(total, (int) JsonPath.read(body, "$.data.total_elements"));
        assertEquals(pages, (int) JsonPath.read(body, "$.data.total_pages"));
    }

    /**
     * La búsqueda deja una sola fila, con su puesto de la cohorte.
     * @param position puesto del alumno buscado
     * @param total filas del conjunto filtrado
     * @param enrolled inscriptos
     */
    @Entonces("recibe solo al alumno del puesto {int} con el total filtrado en {int} y los inscriptos en {int}")
    public void onlyOneStudent(int position, int total, int enrolled) {
        assertEquals(List.of(position), positions());
        assertEquals(studentsByPosition.get(position - 1).toString(),
                JsonPath.read(body, "$.data.rows[0].student_id"));
        assertEquals(total, (int) JsonPath.read(body, "$.data.total_elements"));
        assertEquals(enrolled, (int) JsonPath.read(body, "$.data.total_enrolled"));
    }

    /**
     * El pedido se rechaza con 400 y sin datos.
     * @param expected código HTTP esperado
     */
    @Entonces("el ranking responde {int} por parámetro inválido")
    public void rejected(int expected) {
        assertEquals(expected, httpStatus);
        assertEquals("ROADMAP_RANKING_QUERY_INVALID", JsonPath.read(body, "$.code"));
    }

    /**
     * La lista compacta trae la fila propia y los dos puestos contiguos.
     * @param window filas de la ventana
     * @param total cohorte
     */
    @Entonces("la lista trae {int} filas visibles de {int} inscriptos")
    public void studentWindow(int window, int total) {
        assertEquals(200, httpStatus);
        assertEquals(window, rows("$.data.list[*]").size());
        assertEquals(total, (int) JsonPath.read(body, "$.data.total_enrolled"));
        for (UUID student : studentsByPosition) {
            if (Math.abs(studentsByPosition.indexOf(student) - studentsByPosition.indexOf(viewer)) > 1) {
                assertFalse(body.contains(student.toString()), "la respuesta trae el id de otro alumno");
            }
        }
    }

    /**
     * La vista compacta conserva los puestos contiguos.
     */
    @Entonces("su fila y los dos puestos contiguos siguen visibles")
    public void studentFieldsUntouched() {
        assertEquals(viewer.toString(), JsonPath.read(body, "$.data.me.student_id"));
        assertEquals(8, (int) JsonPath.read(body, "$.data.me.position"));
        assertEquals(List.of(7, 8, 9), JsonPath.read(body, "$.data.top3[*].position"));
        assertEquals(List.of(), JsonPath.read(body, "$.data.bottom3[*].position"));
        assertEquals(List.of(7, 8, 9), JsonPath.read(body, "$.data.list[*].position"));
    }

    private void staff(Map<String, String> params) throws Exception {
        call(Roles.COURSE_PROFESSOR, UUID.randomUUID(), params);
    }

    private void call(String role, UUID userId, Map<String, String> params) throws Exception {
        var result = RankingBddHttp.rankingWith(mvc, courseId, role, userId, params).andReturn().getResponse();
        httpStatus = result.getStatus();
        body = result.getContentAsString();
    }

    private String fullStaffBody() throws Exception {
        return RankingBddHttp.rankingWith(mvc, courseId, Roles.COURSE_PROFESSOR, UUID.randomUUID(), Map.of())
                .andReturn().getResponse().getContentAsString();
    }

    private List<Integer> positions() {
        return JsonPath.read(body, "$.data.rows[*].position");
    }

    private List<Object> rows(String path) {
        return JsonPath.read(body, path);
    }
}
