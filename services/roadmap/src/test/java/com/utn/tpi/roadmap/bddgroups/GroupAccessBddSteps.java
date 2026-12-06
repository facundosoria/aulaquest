package com.utn.tpi.roadmap.bddgroups;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Pasos HTTP de los escenarios BDD por comisión (HU-44, T-44.6): recorrido,
 * gate y lectura de un alumno según las comisiones que le informa Courses.
 * Corren con {@code roadmap-by-group} prendido (ver
 * {@link GroupAccessBddSpringConfiguration}) y con los dobles en memoria de
 * comisiones y restricciones.
 */
public class GroupAccessBddSteps {

    /** Tag del feature: limita los hooks a estos escenarios. */
    private static final String TAG = "@group_access";

    /** Prefijo de la API de Roadmap. */
    private static final String API = "/api/roadmap";

    /** Contexto web con filtros y advice reales. */
    @Autowired
    private WebApplicationContext context;

    /** Matrículas de la cohorte. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Unidades, para anclarlas a su sección de Courses. */
    @Autowired
    private SectionRepository sections;

    /** Nodos, para compartir un desafío del Motor entre unidades. */
    @Autowired
    private NodeRepository nodes;

    /** Lecturas registradas por los alumnos. */
    @Autowired
    private ContentReadingRepository contentReadings;

    /** Comisiones de Courses (doble en memoria con mode=stub). */
    @Autowired
    private CourseGroupsClient courseGroupsClient;

    /** Restricciones de Courses (doble en memoria con mode=stub). */
    @Autowired
    private CourseRestrictionsClient courseRestrictionsClient;

    /** Catálogo del Motor (doble BDD): publica los desafíos a nombre del profesor. */
    @Autowired
    private FixedMotorCatalogClient motorCatalog;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;

    /** Doble de comisiones del escenario. */
    private InMemoryCourseGroupsClient courseGroups;

    /** Doble de restricciones del escenario. */
    private InMemoryCourseRestrictionsClient courseRestrictions;

    /** Cohorte aislada del escenario. */
    private UUID course;

    /** Profesor dueño que arma el roadmap. */
    private final UUID professor = UUID.randomUUID();

    /** Comisiones de la cohorte, por nombre. */
    private final Map<String, CourseGroup> groupsByName = new HashMap<>();

    /** Unidades del escenario, por nombre. */
    private final Map<String, Unit> unitsByName = new HashMap<>();

    /** Alumnos del escenario, por su alias en el Gherkin. */
    private final Map<String, UUID> studentsByAlias = new HashMap<>();

    /** Última respuesta HTTP. */
    private MockHttpServletResponse lastResponse;

    /**
     * Unidad creada por el escenario.
     * @param sectionId unidad de Roadmap
     * @param readingId su nodo de lectura
     * @param challengeId su nodo de desafío
     */
    private record Unit(String sectionId, String readingId, String challengeId) {
    }

    /** Prepara una cohorte nueva y deja los dobles de Courses limpios. */
    @Before(TAG)
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseGroups = (InMemoryCourseGroupsClient) courseGroupsClient;
        courseRestrictions = (InMemoryCourseRestrictionsClient) courseRestrictionsClient;
        courseGroups.reset();
        courseRestrictions.reset();
        motorCatalog.setOwner(professor);
        course = UUID.randomUUID();
        groupsByName.clear();
        unitsByName.clear();
        studentsByAlias.clear();
        lastResponse = null;
    }

    /** Deja Courses disponible para el escenario siguiente. */
    @After(TAG)
    public void tearDown() {
        courseGroups.reset();
        courseRestrictions.reset();
    }

    /**
     * Crea las comisiones de la cohorte.
     * @param first primera comisión
     * @param second segunda comisión
     */
    @Dado("una cohorte con las comisiones {string} y {string}")
    public void cohortWithGroups(String first, String second) {
        for (String name : List.of(first, second)) {
            CourseGroup group = new CourseGroup(UUID.randomUUID(), name);
            groupsByName.put(name, group);
            courseGroups.addGroup(course, group);
        }
    }

    /**
     * Crea una unidad anclada a una sección de Courses sin restricción.
     * @param name nombre de la unidad
     * @throws Exception si falla la API
     */
    @Dado("una unidad general {string} con una lectura y un desafío")
    public void generalUnit(String name) throws Exception {
        unitsByName.put(name, createUnit(name, UUID.randomUUID()));
    }

    /**
     * Crea una unidad cuya sección de Courses está restringida a una comisión.
     * @param name nombre de la unidad
     * @param groupName comisión habilitada
     * @throws Exception si falla la API
     */
    @Dado("una unidad {string} restringida a la comisión {string} con una lectura y un desafío")
    public void restrictedUnit(String name, String groupName) throws Exception {
        UUID courseSectionId = UUID.randomUUID();
        unitsByName.put(name, createUnit(name, courseSectionId));
        courseRestrictions.restrict(courseSectionId, Operator.ANY, group(groupName).id());
    }

    /**
     * Hace que el desafío de una unidad use el mismo desafío del Motor que otra.
     * @param unitName unidad que cambia su desafío
     * @param sourceUnitName unidad de la que toma el desafío
     */
    @Dado("el desafío de {string} usa el mismo desafío del Motor que el de {string}")
    public void sameMotorChallenge(String unitName, String sourceUnitName) {
        NodeEntity source = nodes.findById(UUID.fromString(unit(sourceUnitName).challengeId())).orElseThrow();
        NodeEntity target = nodes.findById(UUID.fromString(unit(unitName).challengeId())).orElseThrow();
        target.setChallengeId(source.getChallengeId());
        nodes.save(target);
    }

    /**
     * Matricula a un alumno en una comisión.
     * @param alias alumno
     * @param groupName comisión
     */
    @Dado("el alumno {string} matriculado en la comisión {string}")
    public void studentInGroup(String alias, String groupName) {
        courseGroups.assign(course, enroll(alias), group(groupName));
    }

    /**
     * Matricula a un alumno en dos comisiones.
     * @param alias alumno
     * @param first primera comisión
     * @param second segunda comisión
     */
    @Dado("el alumno {string} matriculado en las comisiones {string} y {string}")
    public void studentInTwoGroups(String alias, String first, String second) {
        courseGroups.assign(course, enroll(alias), group(first), group(second));
    }

    /**
     * Matricula a un alumno sin ninguna comisión.
     * @param alias alumno
     */
    @Dado("el alumno {string} matriculado sin comisión")
    public void studentWithoutGroup(String alias) {
        courseGroups.assign(course, enroll(alias));
    }

    /** Hace que Courses deje de responder las restricciones. */
    @Dado("las restricciones de Courses no responden")
    public void restrictionsDown() {
        courseRestrictions.setUnavailable(true);
    }

    /**
     * El alumno abre su recorrido sin elegir comisión.
     * @param alias alumno
     * @throws Exception si falla la API
     */
    @Cuando("el alumno {string} abre su recorrido")
    public void opensRoadmap(String alias) throws Exception {
        lastResponse = perform(get(API + "/courses/" + course), asStudent(alias));
    }

    /**
     * El alumno abre su recorrido eligiendo una comisión.
     * @param alias alumno
     * @param groupName comisión elegida
     * @throws Exception si falla la API
     */
    @Cuando("el alumno {string} abre su recorrido de la comisión {string}")
    public void opensRoadmapOfGroup(String alias, String groupName) throws Exception {
        lastResponse = perform(get(API + "/courses/" + course)
                .param("group_id", group(groupName).id().toString()), asStudent(alias));
    }

    /**
     * El Motor consulta el gate del alumno en el desafío de una unidad.
     * @param alias alumno
     * @param unitName unidad
     * @throws Exception si falla la API
     */
    @Cuando("el Motor consulta el gate del alumno {string} en el desafío de {string}")
    public void motorAsksGate(String alias, String unitName) throws Exception {
        lastResponse = gate(alias, unitName);
    }

    /**
     * El alumno intenta registrar la lectura de una unidad.
     * @param alias alumno
     * @param unitName unidad
     * @throws Exception si falla la API
     */
    @Cuando("el alumno {string} intenta registrar la lectura de {string}")
    public void triesToRead(String alias, String unitName) throws Exception {
        lastResponse = perform(post(API + "/nodes/" + unit(unitName).readingId() + "/read"), asStudent(alias));
    }

    /**
     * El recorrido muestra exactamente esta unidad.
     * @param unitName única unidad visible
     * @throws Exception si la respuesta no se puede leer
     */
    @Entonces("su recorrido muestra solo las unidades {string}")
    public void roadmapShowsOnly(String unitName) throws Exception {
        assertThat(visibleUnits()).containsExactly(unitName);
    }

    /**
     * El recorrido muestra exactamente estas dos unidades, en orden.
     * @param first primera unidad
     * @param second segunda unidad
     * @throws Exception si la respuesta no se puede leer
     */
    @Entonces("su recorrido muestra solo las unidades {string} y {string}")
    public void roadmapShowsOnly(String first, String second) throws Exception {
        assertThat(visibleUnits()).containsExactly(first, second);
    }

    /**
     * El recorrido no muestra una unidad.
     * @param unitName unidad oculta
     * @throws Exception si la respuesta no se puede leer
     */
    @Entonces("su recorrido no muestra la unidad {string}")
    public void roadmapHides(String unitName) throws Exception {
        assertThat(visibleUnits()).doesNotContain(unitName);
    }

    /**
     * El gate habilita al alumno en el desafío de una unidad.
     * @param alias alumno
     * @param unitName unidad
     * @throws Exception si falla la API
     */
    @Entonces("el gate habilita al alumno {string} en el desafío de {string}")
    public void gateAllows(String alias, String unitName) throws Exception {
        MockHttpServletResponse response = gate(alias, unitName);
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(response.getContentAsString(), "$.data.eligible")).isTrue();
    }

    /**
     * El gate rechaza al alumno en el desafío de una unidad con un motivo.
     * @param alias alumno
     * @param unitName unidad
     * @param reason motivo esperado
     * @throws Exception si falla la API
     */
    @Entonces("el gate rechaza al alumno {string} en el desafío de {string} con el motivo {string}")
    public void gateRejects(String alias, String unitName, String reason) throws Exception {
        lastResponse = gate(alias, unitName);
        gateRejectsLast(reason);
    }

    /**
     * La última consulta al gate rechazó al alumno con un motivo.
     * @param reason motivo esperado
     * @throws Exception si la respuesta no se puede leer
     */
    @Entonces("el gate rechaza al alumno con el motivo {string}")
    public void gateRejectsLast(String reason) throws Exception {
        assertThat(lastResponse.getStatus()).isEqualTo(200);
        String body = lastResponse.getContentAsString();
        assertThat((Boolean) JsonPath.read(body, "$.data.eligible")).isFalse();
        assertThat((String) JsonPath.read(body, "$.data.reason")).isEqualTo(reason);
    }

    /**
     * La acción del alumno se rechazó por ser de una unidad de otra comisión.
     * @throws Exception si la respuesta no se puede leer
     */
    @Entonces("la acción se rechaza con 403 porque la unidad es de otra comisión")
    public void actionForbiddenByGroup() throws Exception {
        assertThat(lastResponse.getStatus()).isEqualTo(403);
        assertThat(lastResponse.getContentAsString()).contains("otra comisión");
    }

    /**
     * La lectura de una unidad no quedó guardada.
     * @param unitName unidad
     * @param alias alumno
     */
    @Entonces("la lectura de {string} no queda registrada para el alumno {string}")
    public void readingNotStored(String unitName, String alias) {
        assertThat(contentReadings.countByStudentIdAndNodeId(student(alias),
                UUID.fromString(unit(unitName).readingId()))).isZero();
    }

    private Unit createUnit(String name, UUID courseSectionId) throws Exception {
        String sectionId = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + (unitsByName.size() + 1) + "}");
        SectionEntity section = sections.findById(UUID.fromString(sectionId)).orElseThrow();
        section.setCourseSectionId(courseSectionId);
        sections.save(section);
        String readingId = create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"Lectura de " + name + "\",\"sort_order\":1,\"mandatory\":false}");
        String challengeId = create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Desafío de " + name
                        + "\",\"sort_order\":2,\"challenge_id\":\"" + UUID.randomUUID() + "\"}");
        return new Unit(sectionId, readingId, challengeId);
    }

    private String create(String url, String json) throws Exception {
        MockHttpServletResponse response = perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json),
                actingAs(Roles.COURSE_PROFESSOR, professor));
        assertThat(response.getStatus()).as("alta en %s", url).isEqualTo(201);
        return JsonPath.read(response.getContentAsString(), "$.data.id");
    }

    private UUID enroll(String alias) {
        UUID student = studentsByAlias.computeIfAbsent(alias, ignored -> UUID.randomUUID());
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
        return student;
    }

    private MockHttpServletResponse gate(String alias, String unitName) throws Exception {
        return perform(get(API + "/courses/" + course + "/students/" + student(alias) + "/nodes/"
                + unit(unitName).challengeId() + "/eligibility"), actingAsService());
    }

    private List<String> visibleUnits() throws Exception {
        assertThat(lastResponse.getStatus()).as("recorrido").isEqualTo(200);
        return JsonPath.read(lastResponse.getContentAsString(), "$.data.sections[*].name");
    }

    private MockHttpServletResponse perform(MockHttpServletRequestBuilder request, RequestPostProcessor identity)
            throws Exception {
        return mvc.perform(request.with(identity)).andReturn().getResponse();
    }

    private RequestPostProcessor asStudent(String alias) {
        return actingAs(Roles.STUDENT, student(alias));
    }

    private CourseGroup group(String name) {
        CourseGroup group = groupsByName.get(name);
        assertThat(group).as("comisión %s del escenario", name).isNotNull();
        return group;
    }

    private Unit unit(String name) {
        Unit unit = unitsByName.get(name);
        assertThat(unit).as("unidad %s del escenario", name).isNotNull();
        return unit;
    }

    private UUID student(String alias) {
        UUID student = studentsByAlias.get(alias);
        assertThat(student).as("alumno %s del escenario", alias).isNotNull();
        return student;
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

    private static RequestPostProcessor actingAsService() {
        return request -> {
            request.addHeader("X-Principal-Type", "service");
            request.addHeader("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString());
            request.addHeader("X-Service-Id", "challenge-service");
            request.addHeader("X-Service-Scopes", "roadmap.gate.read");
            return request;
        };
    }
}
