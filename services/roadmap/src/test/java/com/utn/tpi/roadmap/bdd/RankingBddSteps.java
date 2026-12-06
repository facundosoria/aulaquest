package com.utn.tpi.roadmap.bdd;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.users.InMemoryUserProfilesClient;
import com.utn.tpi.roadmap.clients.users.UserProfile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.RankingSettings.RankingField;
import com.utn.tpi.roadmap.models.RankingVisibility;
import com.utn.tpi.roadmap.repositories.CourseRankingSettingsRepository;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import com.utn.tpi.roadmap.support.TestOrganization;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Pasos HTTP de los escenarios BDD del ranking por rol (HU-24, T-24.5). */
public class RankingBddSteps {

    /** XP que separa a dos puestos consecutivos: sin empates. */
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

    /** Campos de los compañeros que el profesor ocultó. */
    @Autowired
    private CourseRankingSettingsRepository rankingSettings;

    /** Acceso directo para guardar un valor viejo en la configuración. */
    @Autowired
    private JdbcTemplate jdbc;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;

    /** Cohorte aislada del escenario. */
    private UUID courseId;

    /** Alumnos de la cohorte, del puesto 1 en adelante. */
    private final List<UUID> studentsByPosition = new ArrayList<>();

    /** Alumno que consulta, si el escenario es de alumno. */
    private UUID viewer;

    /** Respuesta del endpoint. */
    private ResultActions response;

    /** Prepara una cohorte nueva por escenario. */
    @Before
    public void setUp() {
        mvc = RankingBddHttp.mvc(context);
        courseId = UUID.randomUUID();
        studentsByPosition.clear();
        viewer = null;
        response = null;
    }

    /**
     * Matricula alumnos con XP distinto: el primero de la lista queda puesto 1.
     * @param amount cantidad de inscriptos
     */
    @Dado("una cohorte con {int} alumnos inscriptos en el ranking")
    public void cohortWithStudents(int amount) {
        for (int position = 1; position <= amount; position++) {
            StudentCourseEntity enrollment = studentCourses.save(
                    RankingBddHttp.enrollment(courseId, (long) (amount - position + 1) * XP_STEP));
            studentsByPosition.add(enrollment.getStudentId());
        }
    }

    /**
     * Un alumno de la cohorte consulta el ranking.
     * @param position puesto del alumno que consulta
     * @throws Exception si falla el request
     */
    @Cuando("el alumno del puesto {int} abre el ranking")
    public void studentOpensRanking(int position) throws Exception {
        viewer = studentsByPosition.get(position - 1);
        response = call(Roles.STUDENT, viewer);
    }

    /**
     * Un alumno que no está matriculado en la cohorte consulta el ranking.
     * @throws Exception si falla el request
     */
    @Cuando("un alumno sin matrícula abre el ranking")
    public void outsiderOpensRanking() throws Exception {
        response = call(Roles.STUDENT, UUID.randomUUID());
    }

    /**
     * El profesor dueño de la cohorte consulta el ranking.
     * @throws Exception si falla el request
     */
    @Cuando("el profesor dueño abre el ranking")
    public void ownerOpensRanking() throws Exception {
        ownership.setOwner(true);
        response = call(Roles.COURSE_PROFESSOR, UUID.randomUUID());
    }

    /**
     * Un profesor de otra cohorte consulta el ranking.
     * @throws Exception si falla el request
     */
    @Cuando("un profesor que no es dueño abre el ranking")
    public void foreignProfessorOpensRanking() throws Exception {
        ownership.setOwner(false);
        try {
            response = call(Roles.COURSE_PROFESSOR, UUID.randomUUID());
        } finally {
            ownership.setOwner(true);
        }
    }

    /**
     * La fila propia viene identificada y en su puesto.
     * @param position puesto esperado
     * @throws Exception si falla la verificación
     */
    @Entonces("ve su fila identificada en el puesto {int}")
    public void seesOwnRow(int position) throws Exception {
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("STUDENT"))
                .andExpect(jsonPath("$.data.me.student_id").value(viewer.toString()))
                .andExpect(jsonPath("$.data.me.position").value(position));
    }

    /**
     * La lista compacta trae la fila propia y las dos vecinas.
     * @throws Exception si falla la verificación
     */
    @Entonces("ve su puesto y los dos puestos contiguos")
    public void seesNeighbors() throws Exception {
        int place = studentsByPosition.indexOf(viewer) + 1;
        response.andExpect(jsonPath("$.data.top3[*].position", contains(place - 1, place, place + 1)))
                .andExpect(jsonPath("$.data.list[*].position", contains(place - 1, place, place + 1)))
                .andExpect(jsonPath("$.data.bottom3").isEmpty());
    }

    /**
     * Sin obligatorios, el corte P10 por puesto no identifica a un alumno.
     * @param place puesto de corte
     * @throws Exception si falla la verificación
     */
    @Entonces("no hay corte P90 y el corte P10 está en el puesto {int}")
    public void onlyRiskCutoff(int place) throws Exception {
        response.andExpect(jsonPath("$.data.cutoffs.p90").value(nullValue()))
                .andExpect(jsonPath("$.data.cutoffs.p10.position").value(place))
                .andExpect(jsonPath("$.data.cutoffs.p10.student_id").doesNotExist());
    }

    /**
     * La respuesta compacta permite identificar únicamente al alumno que consulta.
     * @throws Exception si falla la lectura de la respuesta
     */
    @Entonces("la respuesta solo identifica al alumno que consulta")
    public void responseLeaksNoOtherStudent() throws Exception {
        String body = response.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(body.contains(viewer.toString()));
        for (UUID student : studentsByPosition) {
            if (!student.equals(viewer)) {
                assertFalse(body.contains(student.toString()), "la respuesta trae el id de otro alumno");
            }
        }
        List<String> ids = JsonPath.read(body, "$.data.list[*].student_id");
        assertEquals(List.of(viewer.toString()), ids);
    }

    /**
     * Sin el mínimo de inscriptos no hay cortes y ninguna fila tiene zona.
     * @throws Exception si falla la verificación
     */
    @Entonces("no se muestran cortes ni zonas")
    public void noCutoffsNorZones() throws Exception {
        response.andExpect(jsonPath("$.data.cutoffs").doesNotExist())
                .andExpect(jsonPath("$.data.list[*].zone", everyItem(is("none"))))
                .andExpect(jsonPath("$.data.total_enrolled").value(studentsByPosition.size()));
    }

    /**
     * El profesor recibe todas las filas con su alumno, en orden.
     * @param amount cantidad de alumnos esperada
     * @throws Exception si falla la verificación
     */
    @Entonces("ve a los {int} alumnos identificados")
    public void seesEveryoneIdentified(int amount) throws Exception {
        String[] expected = studentsByPosition.stream().map(UUID::toString).toArray(String[]::new);
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("STAFF"))
                .andExpect(jsonPath("$.data.rows", hasSize(amount)))
                .andExpect(jsonPath("$.data.rows[*].student_id", contains(expected)));
    }

    /** Deja el doble de Users limpio para el escenario siguiente. */
    @After("@ranking")
    public void resetUsers() {
        users.ifAvailable(InMemoryUserProfilesClient::reset);
    }

    /**
     * Users conoce el perfil del alumno de un puesto.
     * @param position puesto del alumno
     * @param firstNames nombres en Users
     * @param lastNames apellidos en Users
     */
    @Dado("Users conoce al alumno del puesto {int} como {string} {string}")
    public void usersKnowsTheStudent(int position, String firstNames, String lastNames) {
        users.getObject().register(new UserProfile(studentsByPosition.get(position - 1), firstNames, lastNames,
                "L" + position, null));
    }

    /** Users deja de responder los perfiles. */
    @Dado("Users no responde los perfiles")
    public void usersIsDown() {
        users.getObject().setUnavailable(true);
    }

    /**
     * La fila del puesto trae el perfil que informó Users.
     * @param position puesto de la fila
     * @param firstNames nombres esperados
     * @param lastNames apellidos esperados
     * @throws Exception si falla la verificación
     */
    @Entonces("la fila del puesto {int} muestra a {string} {string}")
    public void rowShowsTheProfile(int position, String firstNames, String lastNames) throws Exception {
        String row = "$.data.rows[" + (position - 1) + "]";
        response.andExpect(status().isOk())
                .andExpect(jsonPath(row + ".profile.first_names").value(firstNames))
                .andExpect(jsonPath(row + ".profile.last_names").value(lastNames))
                .andExpect(jsonPath(row + ".pseudonym").doesNotExist());
    }

    /**
     * La fila del puesto no tiene perfil y se muestra con el seudónimo.
     * @param position puesto de la fila
     * @param pseudonym seudónimo esperado
     * @throws Exception si falla la verificación
     */
    @Entonces("la fila del puesto {int} se muestra como {string}")
    public void rowShowsThePseudonym(int position, String pseudonym) throws Exception {
        String row = "$.data.rows[" + (position - 1) + "]";
        response.andExpect(status().isOk())
                .andExpect(jsonPath(row + ".pseudonym").value(pseudonym))
                .andExpect(jsonPath(row + ".profile").doesNotExist())
                .andExpect(jsonPath(row + ".student_id").value(studentsByPosition.get(position - 1).toString()));
    }

    /**
     * El endpoint rechaza la consulta.
     * @param httpStatus código HTTP esperado
     * @throws Exception si falla la verificación
     */
    @Entonces("el ranking responde {int}")
    public void rankingResponds(int httpStatus) throws Exception {
        response.andExpect(status().is(httpStatus)).andExpect(jsonPath("$.data").doesNotExist());
    }

    /**
     * El profesor oculta campos a los compañeros en la vista compacta.
     * @param fields nombres de los campos, separados por coma
     */
    @Dado("el profesor oculta a los compañeros {string}")
    public void professorHidesPeerFields(String fields) {
        Set<RankingField> hidden = Arrays.stream(fields.split(",")).map(String::trim)
                .map(RankingField::valueOf).collect(java.util.stream.Collectors.toUnmodifiableSet());
        OrganizationContext.withOrganization(TestOrganization.ID,
                () -> rankingSettings.saveVisibility(courseId, RankingVisibility.COMPACT, hidden, Set.of()));
    }

    /**
     * La configuración guardada trae un nombre que ya no existe.
     * @param stored valor tal como queda en la base
     */
    @Dado("la configuración del curso guarda los campos ocultos {string}")
    public void storedHiddenFields(String stored) {
        OrganizationContext.withOrganization(TestOrganization.ID,
                () -> rankingSettings.saveVisibility(courseId, RankingVisibility.COMPACT, Set.of(), Set.of()));
        jdbc.update("UPDATE course_ranking_settings SET compact_hidden_fields = ? WHERE course_cohort_id = ?",
                stored, courseId);
    }

    /**
     * Ninguna fila ajena trae el campo, en ninguna lista de la vista.
     * @param path campo, con punto para entrar a stats
     * @throws Exception si falla la lectura de la respuesta
     */
    @Entonces("las filas de los compañeros no traen {string}")
    public void peerRowsLack(String path) throws Exception {
        List<JsonNode> peers = rows(false);
        assertFalse(peers.isEmpty(), "la vista no trae filas de compañeros");
        for (JsonNode row : peers) {
            assertTrue(at(row, path).isMissingNode(), "una fila ajena trae " + path);
        }
    }

    /**
     * La fila propia conserva el campo.
     * @param path campo, con punto para entrar a stats
     * @throws Exception si falla la lectura de la respuesta
     */
    @Entonces("su propia fila trae {string}")
    public void ownRowHas(String path) throws Exception {
        JsonNode me = new ObjectMapper().readTree(response.andReturn().getResponse().getContentAsString())
                .path("data").path("me");
        assertFalse(at(me, path).isMissingNode(), "la fila propia no trae " + path);
    }

    private List<JsonNode> rows(boolean own) throws Exception {
        int place = studentsByPosition.indexOf(viewer) + 1;
        JsonNode data = new ObjectMapper().readTree(response.andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString()).path("data");
        List<JsonNode> found = new ArrayList<>();
        for (String list : List.of("top3", "bottom3", "list")) {
            data.path(list).forEach(row -> {
                if ((row.path("position").asInt() == place) == own) {
                    found.add(row);
                }
            });
        }
        return found;
    }

    private static JsonNode at(JsonNode row, String path) {
        JsonNode node = row;
        for (String part : path.split("\\.")) {
            node = node.path(part);
        }
        return node;
    }

    private ResultActions call(String role, UUID userId) throws Exception {
        return RankingBddHttp.ranking(mvc, courseId, role, userId);
    }
}
