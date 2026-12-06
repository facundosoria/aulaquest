package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Pasos HTTP de los escenarios BDD de avance de lectura de la unidad (HU-19, T-19.4). */
public class ReadingProgressBddSteps {

    /** Prefijo privado expuesto por Roadmap. */
    private static final String API = "/api/roadmap";

    /** Contexto web con filtros y advice reales. */
    @Autowired
    private WebApplicationContext context;

    /** Matrículas por escenario. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Cliente MVC contra el stack HTTP de Spring. */
    private MockMvc mvc;

    /** Curso aislado del escenario. */
    private UUID courseId;

    /** Unidad aislada del escenario. */
    private String sectionId;

    /** Profesor que da de alta la unidad y sus contenidos. */
    private UUID professorId;

    /** Alumno aislado del escenario. */
    private UUID studentId;

    /** Ids de los contenidos obligatorios dados de alta en el Dado de la unidad. */
    private List<String> mandatoryNodeIds;

    /** Respuesta de la consulta de avance. */
    private ResultActions response;

    /** Prepara un curso y una unidad nuevos por escenario. */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        mandatoryNodeIds = new ArrayList<>();
        sectionId = null;
        response = null;
    }

    /**
     * Da de alta la unidad con N contenidos obligatorios.
     * @param count cantidad de contenidos obligatorios
     * @throws Exception si falla el alta
     */
    @Dado("una unidad con {int} contenidos obligatorios")
    public void unitWithMandatoryContents(int count) throws Exception {
        createSection();
        for (int i = 0; i < count; i++) {
            mandatoryNodeIds.add(createContentNode(true));
        }
    }

    /**
     * Da de alta la unidad sin ningún contenido obligatorio (con un contenido
     * opcional, para probar que lo opcional no cuenta).
     * @throws Exception si falla el alta
     */
    @Dado("una unidad sin contenido obligatorio")
    public void unitWithoutMandatoryContent() throws Exception {
        createSection();
        createContentNode(false);
    }

    /**
     * Matricula al alumno y marca como leídos los primeros N contenidos
     * obligatorios dados de alta.
     * @param count cantidad de contenidos a marcar como leídos
     * @throws Exception si falla el alta o la lectura
     */
    @Dado("un alumno inscripto que leyó {int} de esos contenidos")
    public void enrolledStudentWhoRead(int count) throws Exception {
        enrollStudent();
        for (int i = 0; i < count; i++) {
            readContent(mandatoryNodeIds.get(i));
        }
    }

    /**
     * Matricula al alumno sin marcar ninguna lectura.
     */
    @Dado("un alumno inscripto")
    public void enrolledStudent() {
        enrollStudent();
    }

    /**
     * El alumno consulta el avance de lectura de la unidad.
     * @throws Exception si falla el request
     */
    @Cuando("consulta el avance de lectura de la unidad")
    public void queriesReadingProgress() throws Exception {
        response = mvc.perform(get(API + "/courses/" + courseId + "/sections/" + sectionId + "/reading-progress")
                .with(actingAs(Roles.STUDENT, studentId)));
    }

    /**
     * Verifica la cantidad de obligatorios leídos sobre el total.
     * @param read obligatorios leídos esperados
     * @param total obligatorios totales esperados
     * @throws Exception si falla la verificación
     */
    @Entonces("ve {int} de {int} obligatorios leídos")
    public void seesReadCount(int read, int total) throws Exception {
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.read_count").value(read))
                .andExpect(jsonPath("$.data.mandatory_total").value(total));
    }

    /**
     * Verifica que la unidad no está completa.
     * @throws Exception si falla la verificación
     */
    @Entonces("la unidad no está completa")
    public void unitIsNotComplete() throws Exception {
        response.andExpect(jsonPath("$.data.complete").value(false));
    }

    /**
     * Verifica que la unidad está completa.
     * @throws Exception si falla la verificación
     */
    @Entonces("la unidad está completa")
    public void unitIsComplete() throws Exception {
        response.andExpect(jsonPath("$.data.complete").value(true));
    }

    private void createSection() throws Exception {
        sectionId = create(API + "/courses/" + courseId + "/sections", "{\"name\":\"Unidad\",\"sort_order\":1}");
    }

    private String createContentNode(boolean mandatory) throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"Lectura-" + UUID.randomUUID()
                        + "\",\"sort_order\":1,\"mandatory\":" + mandatory + ",\"lives_policy\":\"STANDARD\","
                        + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}");
    }

    private void enrollStudent() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        studentCourses.save(state);
    }

    private void readContent(String nodeId) throws Exception {
        mvc.perform(post(API + "/nodes/" + nodeId + "/read").with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk());
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professorId))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    /** Headers que inyecta el Gateway. */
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
