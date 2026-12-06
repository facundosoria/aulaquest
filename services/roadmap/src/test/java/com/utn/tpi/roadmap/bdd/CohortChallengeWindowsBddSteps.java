package com.utn.tpi.roadmap.bdd;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import com.utn.tpi.roadmap.support.TestOrganization;
import io.cucumber.java.After;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static com.utn.tpi.roadmap.support.CohortWindowFixtures.allDates;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Pasos HTTP de las ventanas de la cohorte para el calendario docente (#452). */
public class CohortChallengeWindowsBddSteps {
    /** Prefijo privado expuesto por Roadmap. */
    private static final String API = "/api/roadmap";

    /** Contexto web con filtros y advice reales. */
    @Autowired
    private WebApplicationContext context;
    /** Roadmaps de la cohorte. */
    @Autowired
    private RoadmapRepository roadmaps;
    /** Unidades del roadmap. */
    @Autowired
    private SectionRepository sections;
    /** Nodos de desafío. */
    @Autowired
    private NodeRepository nodes;
    /** Doble de Courses para el dueño de la cohorte. */
    @Autowired
    private CohortOwnershipClient ownership;
    /** Doble del catálogo del Motor. */
    @Autowired
    private MotorCatalogClient motor;
    /** Condiciones de las unidades de Courses, en memoria. */
    @Autowired
    private CourseRestrictionsClient restrictions;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;
    /** Cohorte aislada del escenario. */
    private UUID courseId;
    /** Profesor que consulta. */
    private UUID professorId;
    /** Roadmap principal de la cohorte. */
    private RoadmapEntity roadmap;
    /** Unidad sin anclar a Courses. */
    private SectionEntity unit;
    /** Desafío de cada nombre del escenario. */
    private Map<String, UUID> challengeByName;
    /** Nodo de cada nombre del escenario. */
    private Map<String, UUID> nodeByName;
    /** Unidades creadas, para darles orden. */
    private int unitCount;
    /** Respuesta de las ventanas. */
    private ResultActions response;

    /** Devuelve los dobles compartidos al estado que esperan las demás features. */
    @After
    public void restoreSharedDoubles() {
        ((FixedOwnershipClient) ownership).setOwner(true);
        ((FixedMotorCatalogClient) motor).setMode(FixedMotorCatalogClient.Mode.PUBLISHED);
    }

    /** Crea una cohorte nueva y deja los dobles compartidos en su estado base. */
    @Dado("una cohorte del calendario docente con su roadmap principal")
    public void cohortWithPrimaryRoadmap() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ((FixedMotorCatalogClient) motor).setMode(FixedMotorCatalogClient.Mode.PUBLISHED);
        ((InMemoryCourseRestrictionsClient) restrictions).reset();
        courseId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        challengeByName = new HashMap<>();
        nodeByName = new HashMap<>();
        unitCount = 0;
        response = null;
        roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseId);
        roadmap.setName("Principal");
        roadmap.setPrimary(true);
        roadmap = roadmaps.saveAndFlush(roadmap);
        unit = unit(null);
    }

    /** El profesor del escenario es dueño de la cohorte. */
    @Dado("el profesor es dueño de la cohorte del calendario docente")
    public void professorOwnsTheCohort() {
        ((FixedOwnershipClient) ownership).setOwner(true);
    }

    /** El profesor del escenario no es dueño de la cohorte. */
    @Dado("el profesor no es dueño de la cohorte del calendario docente")
    public void professorDoesNotOwnTheCohort() {
        ((FixedOwnershipClient) ownership).setOwner(false);
    }

    /** Desafío con ventana propia en la unidad sin anclar.
     * @param name nombre del desafío en el escenario
     * @param from fecha ISO de apertura
     * @param until fecha ISO de cierre
     */
    @Dado("el desafío {string} abre el {string} y cierra el {string}")
    public void datedChallenge(String name, String from, String until) {
        challenge(unit, name, day(from), day(until));
    }

    /** Desafío sin fechas en la unidad sin anclar.
     * @param name nombre del desafío en el escenario
     */
    @Dado("el desafío {string} no tiene fechas")
    public void undatedChallenge(String name) {
        challenge(unit, name, null, null);
    }

    /** Desafío en una unidad anclada a Courses con una condición DATE de cierre.
     * @param name nombre del desafío en el escenario
     * @param from fecha ISO de apertura del nodo
     * @param until fecha ISO de cierre del nodo
     * @param coursesUntil fecha ISO de cierre de la condición de Courses
     */
    @Dado("el desafío {string} abre el {string} y cierra el {string} en una unidad de Courses que cierra el {string}")
    public void challengeInCoursesUnit(String name, String from, String until, String coursesUntil) {
        UUID courseSectionId = UUID.randomUUID();
        ((InMemoryCourseRestrictionsClient) restrictions)
                .put(courseSectionId, allDates(null, coursesUntil + "T00:00:00"));
        challenge(unit(courseSectionId), name, day(from), day(until));
    }

    /** Deja al Motor sin responder. */
    @Dado("el Motor no responde al calendario docente")
    public void motorDown() {
        ((FixedMotorCatalogClient) motor).setMode(FixedMotorCatalogClient.Mode.DOWN);
    }

    /** Pide las ventanas de un mes.
     * @param from fecha ISO inicial, inclusiva
     * @param to fecha ISO final, exclusiva
     * @throws Exception si falla el request
     */
    @Cuando("el profesor pide las ventanas de la cohorte del {string} al {string}")
    public void professorAsksRange(String from, String to) throws Exception {
        response = mvc.perform(asProfessor(get(windowsPath())
                .param("from", day(from).toString()).param("to", day(to).toString())));
    }

    /** Pide todas las ventanas, sin rango.
     * @throws Exception si falla el request
     */
    @Cuando("el profesor pide todas las ventanas de la cohorte")
    public void professorAsksAll() throws Exception {
        response = mvc.perform(asProfessor(get(windowsPath())));
    }

    /** Verifica que el calendario tiene un único desafío.
     * @param name nombre del desafío esperado
     * @throws Exception si falla la verificación
     */
    @Entonces("el calendario docente muestra sólo el desafío {string}")
    public void showsOnly(String name) throws Exception {
        assertThat(challengeIds()).containsExactly(challengeByName.get(name).toString());
    }

    /** Verifica el orden de los desafíos.
     * @param names nombres separados por coma, en el orden esperado
     * @throws Exception si falla la verificación
     */
    @Entonces("el calendario docente muestra los desafíos {string} en ese orden")
    public void showsInOrder(String names) throws Exception {
        List<String> expected = Arrays.stream(names.split(","))
                .map(String::trim).map(name -> challengeByName.get(name).toString()).toList();
        assertThat(challengeIds()).containsExactlyElementsOf(expected);
    }

    /** Verifica el cierre informado de un desafío.
     * @param name nombre del desafío
     * @param until fecha ISO de cierre esperada
     * @throws Exception si falla la verificación
     */
    @Entonces("el desafío {string} cierra el {string} en el calendario docente")
    public void closesOn(String name, String until) throws Exception {
        response.andExpect(jsonPath("$.data[?(@.challenge_id == '" + challengeByName.get(name) + "')].until")
                .value(day(until).toString()));
    }

    /** Compara la ventana del calendario con la del endpoint de a uno.
     * @param name nombre del desafío
     * @throws Exception si falla la verificación
     */
    @Entonces("la ventana de {string} en el calendario docente coincide con su ventana de a uno")
    public void matchesSingleWindow(String name) throws Exception {
        String calendar = response.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String single = mvc.perform(asProfessor(get(API + "/courses/" + courseId + "/challenges/"
                        + challengeByName.get(name) + "/window").param("node_id", nodeByName.get(name).toString())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> calendarUntil = JsonPath.read(calendar, "$.data[*].until");
        List<String> calendarFrom = JsonPath.read(calendar, "$.data[*].from");
        assertThat(calendarUntil).containsExactly((String) JsonPath.read(single, "$.data.until"));
        assertThat(calendarFrom).containsExactly((String) JsonPath.read(single, "$.data.from"));
    }

    /** Verifica el rechazo por permisos.
     * @throws Exception si falla la verificación
     */
    @Entonces("el calendario docente se rechaza por falta de permiso")
    public void rejectedForbidden() throws Exception {
        response.andExpect(status().isForbidden());
    }

    /** Verifica el rechazo del rango.
     * @throws Exception si falla la verificación
     */
    @Entonces("el calendario docente se rechaza por rango inválido")
    public void rejectedRange() throws Exception {
        response.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_CALENDAR_RANGE_INVALID"));
    }

    /** Ids de desafío de la respuesta, en orden.
     * @return los challenge_id
     * @throws Exception si la respuesta no es 200
     */
    private List<String> challengeIds() throws Exception {
        String body = response.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data[*].challenge_id");
    }

    /** Unidad del roadmap principal.
     * @param courseSectionId sección de Courses, o null
     * @return la unidad guardada
     */
    private SectionEntity unit(UUID courseSectionId) {
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName("Unidad");
        section.setSortOrder(++unitCount);
        section.setCourseSectionId(courseSectionId);
        return sections.saveAndFlush(section);
    }

    /** Guarda un nodo práctico con su desafío y lo registra por nombre.
     * @param section unidad del nodo
     * @param name nombre del desafío en el escenario
     * @param from apertura, o null
     * @param until cierre, o null
     */
    private void challenge(SectionEntity section, String name, Instant from, Instant until) {
        UUID challengeId = UUID.randomUUID();
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setName(name);
        node.setSortOrder(challengeByName.size() + 1);
        node.setChallengeId(challengeId);
        node.setAvailableFrom(from);
        node.setAvailableUntil(until);
        challengeByName.put(name, challengeId);
        nodeByName.put(name, nodes.saveAndFlush(node).getId());
    }

    /** Ruta de las ventanas de la cohorte.
     * @return la ruta
     */
    private String windowsPath() {
        return API + "/courses/" + courseId + "/challenges/windows";
    }

    /** Fecha ISO a la medianoche UTC.
     * @param date fecha ISO
     * @return el instante
     */
    private static Instant day(String date) {
        return LocalDate.parse(date).atStartOfDay().toInstant(ZoneOffset.UTC);
    }

    /** Agrega los headers del Gateway del profesor del escenario.
     * @param request request base
     * @return request autenticado
     */
    private MockHttpServletRequestBuilder asProfessor(MockHttpServletRequestBuilder request) {
        return request.header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganization.ID.toString())
                .header("X-User-Id", professorId.toString())
                .header("X-User-Roles", Roles.COURSE_PROFESSOR);
    }
}
