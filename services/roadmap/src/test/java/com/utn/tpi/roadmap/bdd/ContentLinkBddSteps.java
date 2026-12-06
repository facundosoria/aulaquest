package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.MaterialPublicationStatus;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.support.FixedCoursesMaterialClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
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

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos de los escenarios de vinculación de contenido (HU-04, T-04.4): material
 * publicado, en borrador y de otra cohorte, más la unidad sin sincronizar y Courses
 * caído. Flujo real contra H2 por HTTP, con dobles fijos para pertenencia y material.
 */
public class ContentLinkBddSteps {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Nodos, para leer el vínculo guardado. */
    @Autowired
    private NodeRepository nodes;

    /** Unidades, para anclarlas a su sección de Courses. */
    @Autowired
    private SectionRepository sections;

    /** Pertenencia mutable por escenario (ya la setea "un profesor dueño de la cohorte"). */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Material de Courses mutable por escenario. */
    @Autowired
    private FixedCoursesMaterialClient courses;

    /** Cliente HTTP de mentira. */
    private MockMvc mvc;

    /** Cohorte del escenario. */
    private UUID courseId;

    /** Profesor del escenario. */
    private UUID professorId;

    /** Sección de Courses a la que se ancla la unidad. */
    private UUID courseSectionId;

    /** Material que el profesor intenta vincular. */
    private UUID materialId;

    /** Nodo de contenido del escenario. */
    private String nodeId;

    /** Última respuesta. */
    private ResultActions response;

    /**
     * Estado fresco por escenario.
     */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        courseSectionId = UUID.randomUUID();
        materialId = UUID.randomUUID();
        nodeId = null;
        response = null;
        ownership.setOwner(true);
        courses.reset();
    }

    /**
     * Nodo de contenido en una unidad anclada a su sección de Courses (HU-36).
     */
    @Dado("un nodo de contenido en una unidad sincronizada con Courses")
    public void contentNodeInSyncedUnit() throws Exception {
        String sectionId = createSection();
        SectionEntity unit = sections.findById(UUID.fromString(sectionId)).orElseThrow();
        unit.setCourseSectionId(courseSectionId);
        sections.save(unit);
        nodeId = createContentNode(sectionId);
    }

    /**
     * Nodo de contenido en una unidad que todavía no se sincronizó con Courses.
     */
    @Dado("un nodo de contenido en una unidad sin sincronizar con Courses")
    public void contentNodeInUnsyncedUnit() throws Exception {
        nodeId = createContentNode(createSection());
    }

    /**
     * Courses tiene el material publicado en la sección de la unidad.
     */
    @Dado("un material publicado en la sección de Courses de la unidad")
    public void publishedMaterialInTheUnitSection() {
        courses.add(material(courseSectionId, MaterialPublicationStatus.PUBLISHED));
    }

    /**
     * Courses tiene el material en la sección de la unidad, pero en borrador.
     */
    @Dado("un material en borrador en la sección de Courses de la unidad")
    public void draftMaterialInTheUnitSection() {
        courses.add(material(courseSectionId, MaterialPublicationStatus.DRAFT));
    }

    /**
     * El material existe y está publicado, pero en una sección de otra cohorte:
     * el lote de la sección de la unidad no lo trae.
     */
    @Dado("un material publicado en una sección de otra cohorte")
    public void publishedMaterialOfAnotherCohort() {
        courses.add(material(UUID.randomUUID(), MaterialPublicationStatus.PUBLISHED));
    }

    /**
     * Courses no responde el lote de material.
     */
    @Dado("Courses está caído al vincular")
    public void coursesIsDown() {
        courses.setUnavailable(true);
    }

    /**
     * El profesor vincula el nodo al material por PATCH.
     */
    @Cuando("vinculo el nodo a ese material")
    public void linkTheNode() throws Exception {
        response = mvc.perform(patch(API + "/nodes/" + nodeId + "/content").with(professor())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content_id\":\"" + materialId + "\"}"));
    }

    /**
     * Código HTTP de la vinculación.
     * @param expected código esperado
     */
    @Entonces("el vínculo responde {int}")
    public void linkAnswers(int expected) throws Exception {
        response.andExpect(status().is(expected));
    }

    /**
     * Código HTTP y motivo del rechazo.
     * @param expected código esperado
     * @param message fragmento del mensaje de error
     */
    @Entonces("el vínculo responde {int} con el mensaje {string}")
    public void linkAnswersWithMessage(int expected, String message) throws Exception {
        response.andExpect(status().is(expected))
                .andExpect(jsonPath("$.detail").value(containsString(message)));
    }

    /**
     * El vínculo quedó guardado en el nodo.
     */
    @Entonces("el nodo queda vinculado a ese material")
    public void nodeIsLinked() {
        assertEquals(materialId, linkedTo());
    }

    /**
     * Ningún rechazo deja el vínculo guardado.
     */
    @Entonces("el nodo queda sin material vinculado")
    public void nodeIsNotLinked() {
        assertNull(linkedTo());
    }

    /**
     * El grafo del curso devuelve el material vinculado en el nodo.
     */
    @Entonces("el recorrido muestra el material vinculado en el nodo")
    public void graphShowsTheLink() throws Exception {
        mvc.perform(get(API + "/courses/" + courseId).with(professor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + nodeId + "')].content_id")
                        .value(materialId.toString()));
    }

    /**
     * Cantidad de lotes que la vinculación le pidió a Courses.
     * @param expected llamadas esperadas
     */
    @Entonces("la vinculación consultó a Courses {int} vez/veces")
    public void coursesWasAsked(int expected) {
        assertEquals(expected, courses.calls());
    }

    private CourseMaterial material(UUID sectionId, MaterialPublicationStatus status) {
        return new CourseMaterial(materialId, sectionId, "Punteros", "FILE", status, null, null);
    }

    private UUID linkedTo() {
        return nodes.findById(UUID.fromString(nodeId)).orElseThrow().getContentId();
    }

    private String createSection() throws Exception {
        return create(API + "/courses/" + courseId + "/sections", "{\"name\":\"Unidad\",\"sort_order\":1}");
    }

    private String createContentNode(String sectionId) throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"Lectura-" + UUID.randomUUID()
                        + "\",\"sort_order\":1,\"available\":false}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    /**
     * Headers que inyecta el Gateway.
     * @return post-procesador del request
     */
    private RequestPostProcessor professor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professorId.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
