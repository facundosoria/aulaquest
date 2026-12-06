package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.MaterialPublicationStatus;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.support.FixedCoursesMaterialClient;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import io.cucumber.java.es.Y;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos de los escenarios de material por unidad (HU-46, T-46.4).
 * Flujo real contra H2: grafo por servicio, vínculo con Courses por
 * repositorio y la lectura por HTTP, con un doble de Courses que cuenta las
 * llamadas. El alumno sale de los headers del Gateway (T-01.7).
 */
public class UnitMaterialsBddSteps {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Alta de secciones, nodos y prerrequisitos. */
    @Autowired
    private GraphService graph;

    /** Dobles compartidos: se resetean por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Dobles compartidos: se resetean por escenario. */
    @Autowired
    private FixedMotorCatalogClient motorCatalog;

    /** Courses simulado: material conocido, caída y llamadas. */
    @Autowired
    private FixedCoursesMaterialClient courses;

    /** Inscripciones de alumnos. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Nodos, para vincular el material. */
    @Autowired
    private NodeRepository nodes;

    /** Secciones, para anclarlas a Courses. */
    @Autowired
    private SectionRepository sections;

    /** Cliente HTTP de mentira. */
    private MockMvc mvc;

    /** Cohorte del escenario. */
    private UUID courseId;

    /** Alumno del header del Gateway. */
    private UUID studentId;

    /** Unidades creadas hasta ahora. */
    private int units;

    /** Última unidad del escenario, para cambiar su visibilidad o ventana. */
    private UUID lastSectionId;

    /** Respuesta del material. */
    private ResultActions response;

    /**
     * Estado fresco por escenario.
     */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        ownership.setOwner(true);
        motorCatalog.setMode(FixedMotorCatalogClient.Mode.PUBLISHED);
        courses.reset();
        courseId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        units = 0;
        lastSectionId = null;
        response = null;
    }

    /**
     * Matricula al alumno en el curso.
     */
    @Y("un alumno inscripto en el curso del material")
    public void enrolledStudent() {
        StudentCourseEntity entity = new StudentCourseEntity();
        entity.setCourseCohortId(courseId);
        entity.setStudentId(studentId);
        entity.setActive(true);
        studentCourses.save(entity);
    }

    /**
     * Unidad sin prerrequisitos y material publicado.
     */
    @Dado("una unidad desbloqueada con material publicado en Courses")
    public void unlockedUnit() {
        unit(false, true);
    }

    /**
     * Otra unidad libre, igual que la anterior.
     */
    @Y("otra unidad desbloqueada con material publicado en Courses")
    public void anotherUnlockedUnit() {
        unit(false, true);
    }

    /**
     * Unidad cuyo nodo exige un prerrequisito sin superar.
     */
    @Y("una unidad bloqueada por prerrequisito con material publicado en Courses")
    public void lockedUnit() {
        unit(true, true);
    }

    /**
     * Unidad libre cuyo material Courses ya no devuelve.
     */
    @Y("una unidad desbloqueada con material ausente en Courses")
    public void unitWithMissingMaterial() {
        unit(false, false);
    }

    /**
     * Unidad libre cuyo material Courses devuelve en borrador, aun con una URL.
     */
    @Y("una unidad desbloqueada con material en borrador en Courses")
    public void unitWithDraftMaterial() {
        unit(false, true, MaterialPublicationStatus.DRAFT);
    }

    /**
     * Simula la caída de Courses.
     */
    @Y("Courses no responde")
    public void coursesDown() {
        courses.setUnavailable(true);
    }

    /** Oculta la unidad sin borrar sus nodos ni el material de Courses. */
    @Y("la unidad del material está oculta al alumno")
    public void hideMaterialUnit() {
        var section = sections.findById(lastSectionId).orElseThrow();
        section.setVisible(false);
        sections.saveAndFlush(section);
    }

    /** El material vive en una subsección visible dentro de una raíz oculta. */
    @Y("el material está en una subsección visible de una unidad oculta")
    public void moveMaterialUnderHiddenParent() {
        var parent = sections.findById(lastSectionId).orElseThrow();
        var node = nodes.findBySectionOrderBySortOrderAsc(parent).get(0);
        // Move the Courses anchor with the material; active sections cannot share it.
        UUID courseSectionId = parent.getCourseSectionId();
        parent.setCourseSectionId(null);
        sections.saveAndFlush(parent);
        SectionEntity child = new SectionEntity();
        child.setRoadmap(parent.getRoadmap());
        child.setParentSection(parent);
        child.setName("Zona visible de raíz oculta");
        child.setSortOrder(1);
        child.setCourseSectionId(courseSectionId);
        sections.saveAndFlush(child);
        node.setSection(child);
        nodes.saveAndFlush(node);
        parent.setVisible(false);
        sections.saveAndFlush(parent);
    }

    /** Conserva la unidad visible, pero con apertura futura. */
    @Y("la unidad del material todavía no abrió")
    public void postponeMaterialUnit() {
        var section = sections.findById(lastSectionId).orElseThrow();
        section.setAvailableFrom(Instant.parse("2999-01-01T00:00:00Z"));
        sections.saveAndFlush(section);
    }

    /**
     * El nombre y los materiales de unidades ocultas no se publican.
     * @throws Exception si falla la aserción HTTP
     */
    @Y("el listado de material no contiene unidades")
    public void noUnits() throws Exception {
        response.andExpect(jsonPath("$.data.units").isEmpty());
    }

    /**
     * Pide el material con rol de estudiante.
     * @throws Exception si falla el request
     */
    @Cuando("el alumno pide el material del curso")
    public void requestMaterials() throws Exception {
        response = mvc.perform(get(API + "/courses/" + courseId + "/materials")
                .with(actingAs(Roles.STUDENT, studentId)));
    }

    /**
     * Respuesta con el código esperado.
     * @param code código HTTP
     * @throws Exception si falla la aserción
     */
    @Entonces("el pedido de material responde {int}")
    public void statusIs(int code) throws Exception {
        response.andExpect(status().is(code));
    }

    /**
     * Material abierto: estado, título y URL presentes.
     * @param unit número de unidad, desde 1
     * @param expected estado esperado
     * @throws Exception si falla la aserción
     */
    @Y("el material de la unidad {int} está {string} con título y URL de acceso")
    public void openable(int unit, String expected) throws Exception {
        String base = "$.data.units[" + (unit - 1) + "].materials[0]";
        response.andExpect(jsonPath(base + ".status").value(expected))
                .andExpect(jsonPath(base + ".node_id").exists())
                .andExpect(jsonPath(base + ".title").value("Guía"))
                .andExpect(jsonPath(base + ".access_url").exists());
    }

    /**
     * Material sin título ni URL: bloqueado o no disponible.
     * @param unit número de unidad, desde 1
     * @param expected estado esperado
     * @throws Exception si falla la aserción
     */
    @Y("el material de la unidad {int} está {string} sin título ni URL de acceso")
    public void hidden(int unit, String expected) throws Exception {
        String base = "$.data.units[" + (unit - 1) + "].materials[0]";
        response.andExpect(jsonPath(base + ".status").value(expected))
                .andExpect(jsonPath(base + ".node_id").exists())
                .andExpect(jsonPath(base + ".content_id").exists())
                .andExpect(jsonPath(base + ".title").doesNotExist())
                .andExpect(jsonPath(base + ".access_url").doesNotExist());
    }

    /**
     * Material en borrador: se informa el estado y el título, pero no la URL.
     * @param unit número de unidad, desde 1
     * @param expected estado esperado
     * @throws Exception si falla la aserción
     */
    @Y("el material de la unidad {int} está {string} con título pero sin URL de acceso")
    public void draftWithoutUrl(int unit, String expected) throws Exception {
        String base = "$.data.units[" + (unit - 1) + "].materials[0]";
        response.andExpect(jsonPath(base + ".status").value(expected))
                .andExpect(jsonPath(base + ".node_id").exists())
                .andExpect(jsonPath(base + ".title").value("Guía"))
                .andExpect(jsonPath(base + ".access_url").doesNotExist())
                .andExpect(jsonPath(base + ".access_url_expires_at").doesNotExist());
    }

    /**
     * Cantidad exacta de llamadas a Courses.
     * @param expected llamadas esperadas
     */
    @Y("Courses recibió exactamente {int} llamada")
    public void exactCalls(int expected) {
        assertEquals(expected, courses.calls());
    }

    /**
     * Courses nunca fue consultado.
     */
    @Y("Courses no recibió ninguna llamada")
    public void noCalls() {
        assertEquals(0, courses.calls());
    }

    /**
     * Crea una unidad anclada a Courses con un nodo de contenido vinculado.
     * @param locked si el nodo tiene un prerrequisito sin superar
     * @param inCourses si Courses devuelve el material
     */
    private void unit(boolean locked, boolean inCourses) {
        unit(locked, inCourses, MaterialPublicationStatus.PUBLISHED);
    }

    /**
     * Crea una unidad anclada a Courses con un nodo de contenido vinculado.
     * @param locked si el nodo tiene un prerrequisito sin superar
     * @param inCourses si Courses devuelve el material
     * @param status estado de publicación con el que Courses devuelve el material
     */
    private void unit(boolean locked, boolean inCourses, MaterialPublicationStatus status) {
        units++;
        UUID sectionId = graph.createSection(courseId, new SectionRequest("Unidad HU-46 " + units, units)).id();
        lastSectionId = sectionId;
        UUID courseSectionId = UUID.randomUUID();
        sections.findById(sectionId).ifPresent(section -> {
            section.setCourseSectionId(courseSectionId);
            sections.save(section);
        });
        UUID nodeId = contentNode(sectionId, "Lectura HU-46 " + units);
        UUID contentId = UUID.randomUUID();
        nodes.findById(nodeId).ifPresent(node -> {
            node.setContentId(contentId);
            nodes.save(node);
        });
        if (locked) {
            UUID otherSection = graph.createSection(courseId,
                    new SectionRequest("Previa HU-46 " + units, 100 + units)).id();
            graph.addPrerequisite(nodeId, contentNode(otherSection, "Previo HU-46 " + units));
        }
        if (inCourses) {
            courses.add(new CourseMaterial(contentId, courseSectionId, "Guía", "FILE",
                    status, "https://cdn/" + contentId, null));
        }
    }

    /**
     * Crea un nodo de contenido en la sección.
     * @param sectionId sección
     * @param name nombre del nodo
     * @return el id del nodo
     */
    private UUID contentNode(UUID sectionId, String name) {
        return graph.createNode(sectionId,
                new NodeRequest(NodeType.CONTENT,name,1,null,true,LivesPolicy.STANDARD,null,null,null,"https://example.com/guia",com.utn.tpi.roadmap.models.ResourceType.PDF,null,null,null,null,null,null,null,null,null,null,null,null, null)).id();
    }

    /**
     * Headers que inyecta el Gateway.
     * @param role rol en X-User-Roles
     * @param userId X-User-Id
     * @return el procesador que agrega los headers
     */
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
