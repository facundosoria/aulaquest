package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.clients.accounting.InMemoryLostLivesClient;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.context.WebApplicationContext;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos HTTP de los escenarios BDD del desempate por vidas perdidas (HU-25,
 * T-25.2). Sus hooks solo corren en los escenarios con el tag del feature.
 */
public class RankingLostLivesBddSteps {

    /** Tag del feature: limita los hooks a estos escenarios. */
    private static final String TAG = "@ranking_lost_lives";

    /** Contexto web con filtros y advice reales. */
    @Autowired
    private WebApplicationContext context;

    /** Matrículas con su XP acumulado. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Pertenencia de la cohorte controlable, sin red. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Doble del lote de vidas perdidas de Accounting; solo existe con mode=stub. */
    @Autowired
    private ObjectProvider<InMemoryLostLivesClient> accounting;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;

    /** Cohorte aislada del escenario. */
    private UUID courseId;

    /** Alumnos del escenario, por su alias en el Gherkin. */
    private final Map<String, UUID> studentsByAlias = new HashMap<>();

    /** Respuesta del endpoint. */
    private ResultActions response;

    /** Prepara una cohorte nueva por escenario. */
    @Before(TAG)
    public void setUp() {
        mvc = RankingBddHttp.mvc(context);
        courseId = UUID.randomUUID();
        studentsByAlias.clear();
        response = null;
    }

    /** Vacía el doble de Accounting para el escenario siguiente. */
    @After(TAG)
    public void resetAccounting() {
        accounting().reset();
    }

    /**
     * Matricula a dos alumnos con el mismo XP y sin insignias.
     * @param first alias del primer alumno
     * @param second alias del segundo alumno
     * @param xp XP de los dos
     */
    @Dado("una cohorte con {string} y {string} empatados en {int} XP")
    public void twoTiedStudents(String first, String second, int xp) {
        for (String alias : new String[] {first, second}) {
            studentsByAlias.put(alias,
                    studentCourses.save(RankingBddHttp.enrollment(courseId, xp)).getStudentId());
        }
    }

    /**
     * Accounting informa las vidas perdidas de los dos alumnos.
     * @param first alias del primer alumno
     * @param firstLost vidas que perdió el primero
     * @param second alias del segundo alumno
     * @param secondLost vidas que perdió el segundo
     */
    @Dado("Accounting informa que {string} perdió {int} vidas y {string} perdió {int}")
    public void accountingReports(String first, int firstLost, String second, int secondLost) {
        accounting().register(courseId, student(first), firstLost);
        accounting().register(courseId, student(second), secondLost);
    }

    /** Accounting deja de responder el lote de vidas perdidas. */
    @Dado("Accounting no responde las vidas perdidas")
    public void accountingIsDown() {
        accounting().setUnavailable(true);
    }

    /**
     * El profesor dueño de la cohorte consulta el ranking.
     * @throws Exception si falla el request
     */
    @Cuando("el profesor dueño consulta el ranking con desempate")
    public void ownerOpensRanking() throws Exception {
        ownership.setOwner(true);
        response = RankingBddHttp.ranking(mvc, courseId, Roles.COURSE_PROFESSOR, UUID.randomUUID());
    }

    /**
     * Un alumno de la cohorte consulta el ranking.
     * @param alias alias del alumno
     * @throws Exception si falla el request
     */
    @Cuando("{string} consulta el ranking con desempate")
    public void studentOpensRanking(String alias) throws Exception {
        response = RankingBddHttp.ranking(mvc, courseId, Roles.STUDENT, student(alias));
    }

    /**
     * Orden de las dos filas del profesor.
     * @param first alias del puesto 1
     * @param second alias del puesto 2
     * @throws Exception si falla la verificación
     */
    @Entonces("el puesto 1 es de {string} y el puesto 2 es de {string}")
    public void orderIs(String first, String second) throws Exception {
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rows[*].student_id",
                        contains(student(first).toString(), student(second).toString())))
                .andExpect(jsonPath("$.data.rows[*].position", contains(1, 2)));
    }

    /**
     * Las dos filas informan que las separaron las vidas perdidas.
     * @throws Exception si falla la verificación
     */
    @Entonces("las dos filas informan el desempate por vidas perdidas")
    public void tiebreakIsLostLives() throws Exception {
        response.andExpect(jsonPath("$.data.rows[*].stats.tiebreak", everyItem(is("lost_lives"))));
    }

    /**
     * Fila propia del alumno, con su puesto y sus vidas perdidas.
     * @param position puesto esperado
     * @param lostLives vidas perdidas esperadas
     * @throws Exception si falla la verificación
     */
    @Entonces("su fila está en el puesto {int} con {int} vidas perdidas")
    public void ownRow(int position, int lostLives) throws Exception {
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.me.position").value(position))
                .andExpect(jsonPath("$.data.me.stats.lost_lives").value(lostLives));
    }

    /**
     * Sin criterio que las separe, las dos filas quedan en el mismo puesto.
     * @param position puesto compartido
     * @throws Exception si falla la verificación
     */
    @Entonces("las dos filas comparten el puesto {int}")
    public void rowsShareThePosition(int position) throws Exception {
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rows[*].position", contains(position, position)));
    }

    /**
     * El dato viaja sin valor: nunca como cero.
     * @throws Exception si falla la verificación
     */
    @Entonces("ninguna fila informa vidas perdidas")
    public void noRowReportsLostLives() throws Exception {
        response.andExpect(jsonPath("$.data.rows[*].stats.lost_lives", everyItem(nullValue())));
    }

    private UUID student(String alias) {
        UUID student = studentsByAlias.get(alias);
        assertNotNull(student, "el escenario no define al alumno \"" + alias + "\"");
        return student;
    }

    private InMemoryLostLivesClient accounting() {
        InMemoryLostLivesClient client = accounting.getIfAvailable();
        assertNotNull(client, "estos escenarios necesitan app.clients.lost-lives.mode=stub");
        return client;
    }
}
