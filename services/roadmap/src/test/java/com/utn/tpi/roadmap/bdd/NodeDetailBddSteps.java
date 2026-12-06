package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.MaterialPublicationStatus;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.entities.ContentReadingEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.ResourceType;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos de los escenarios de detalle de nodo (HU-05, T-05.3).
 * Flujo real contra H2: secciones y nodos por el servicio de grafo,
 * inscripción por repositorio y el detalle por HTTP. El alumno sale de
 * los headers del Gateway; nunca de la URL ni del body (T-01.7).
 */
public class NodeDetailBddSteps {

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

    /** Lecturas registradas del alumno. */
    @Autowired
    private ContentReadingRepository contentReadings;

    /** Cliente HTTP de mentira. */
    private MockMvc mvc;

    /** Cohorte del escenario. */
    private UUID courseId;

    /** Nodo consultado. */
    private UUID nodeId;

    /** Alumno del header del Gateway. */
    private UUID studentId;

    /** Respuesta del detalle. */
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
        nodeId = null;
        studentId = UUID.randomUUID();
        response = null;
    }

    /**
     * Matricula al alumno en el curso.
     */
    @Dado("un alumno inscripto en el curso")
    public void enrolledStudent() {
        StudentCourseEntity entity = new StudentCourseEntity();
        entity.setCourseCohortId(courseId);
        entity.setStudentId(studentId);
        entity.setActive(true);
        studentCourses.save(entity);
    }

    /**
     * Solo identidad del Gateway, sin inscripción.
     */
    @Dado("un alumno autenticado")
    public void authenticatedStudent() {
        // La identidad viaja en los headers; nada que preparar.
    }

    /**
     * Contenido sin prerrequisitos: queda desbloqueado.
     */
    @Dado("un nodo de contenido desbloqueado del curso")
    public void unlockedContentNode() {
        nodeId = contentNode(courseId, "Unidad HU-05 A", "Contenido HU-05 libre");
    }

    /**
     * Contenido con un prerrequisito sin superar: queda bloqueado.
     */
    @Dado("un nodo de contenido bloqueado del curso")
    public void lockedContentNode() {
        UUID prerequisite = contentNode(courseId, "Unidad HU-05 B", "Previo HU-05");
        nodeId = contentNode(courseId, "Unidad HU-05 C", "Contenido HU-05 trabado");
        graph.addPrerequisite(nodeId, prerequisite);
    }

    /**
     * Contenido de otra cohorte.
     */
    @Dado("un nodo de contenido de otro curso")
    public void foreignContentNode() {
        nodeId = contentNode(UUID.randomUUID(), "Unidad HU-05 X", "Contenido HU-05 ajeno");
    }

    /**
     * Pide el detalle con rol de estudiante.
     * @throws Exception si falla el request
     */
    @Cuando("el alumno abre el detalle del nodo")
    public void openDetail() throws Exception {
        response = mvc.perform(detail(courseId, nodeId).with(actingAs(Roles.STUDENT, studentId)));
    }

    /**
     * Pide el detalle de un nodo ajeno con rol de estudiante.
     * @throws Exception si falla el request
     */
    @Cuando("el alumno intenta abrir el detalle del nodo")
    public void tryOpenDetail() throws Exception {
        openDetail();
    }

    /**
     * Detalle visible con el estado esperado.
     * @param expected UNLOCKED o LOCKED
     * @throws Exception si falla la aserción
     */
    @Entonces("la respuesta es 200 con estado {string}")
    public void statusIs(String expected) throws Exception {
        response.andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value(expected));
    }

    /**
     * Acceso a cohorte ajena: prohibido.
     * @throws Exception si falla la aserción
     */
    @Entonces("la respuesta es 403")
    public void forbidden() throws Exception {
        response.andExpect(status().isForbidden());
    }

    /**
     * Detalle completo del nodo desbloqueado.
     * @throws Exception si falla la aserción
     */
    @Entonces("el detalle incluye título, tipo, obligatoriedad y lectura propia")
    public void fullDetail() throws Exception {
        response.andExpect(jsonPath("$.data.title").value("Contenido HU-05 libre"))
                .andExpect(jsonPath("$.data.type").value("CONTENT"))
                .andExpect(jsonPath("$.data.mandatory").value(true))
                .andExpect(jsonPath("$.data.read_by_me").value(false));
    }

    /**
     * Detalle oculto: solo id, sin título ni material.
     * @throws Exception si falla la aserción
     */
    @Entonces("el detalle solo trae el id sin título ni material")
    public void hiddenDetail() throws Exception {
        response.andExpect(jsonPath("$.data.id").value(nodeId.toString()))
                .andExpect(jsonPath("$.data.title").doesNotExist())
                .andExpect(jsonPath("$.data.type").doesNotExist())
                .andExpect(jsonPath("$.data.mandatory").doesNotExist())
                .andExpect(jsonPath("$.data.read_by_me").doesNotExist());
    }

    /**
     * Contenido libre cuyo material Courses devuelve publicado.
     */
    @Dado("un nodo de contenido desbloqueado con material publicado en Courses")
    public void unlockedWithPublishedMaterial() {
        nodeId = materialNode(false, MaterialPublicationStatus.PUBLISHED, true);
    }

    /**
     * Contenido con prerrequisito sin superar y material publicado en Courses.
     */
    @Dado("un nodo de contenido bloqueado con material publicado en Courses")
    public void lockedWithPublishedMaterial() {
        nodeId = materialNode(true, MaterialPublicationStatus.PUBLISHED, true);
    }

    /**
     * Contenido libre cuyo material Courses ya no devuelve.
     */
    @Dado("un nodo de contenido desbloqueado con material ausente en Courses")
    public void unlockedWithMissingMaterial() {
        nodeId = materialNode(false, MaterialPublicationStatus.PUBLISHED, false);
    }

    /**
     * Contenido libre cuyo material Courses devuelve en borrador, sin URL.
     */
    @Dado("un nodo de contenido desbloqueado con material en borrador en Courses")
    public void unlockedWithDraftMaterial() {
        nodeId = materialNode(false, MaterialPublicationStatus.DRAFT, true);
    }

    /**
     * Contenido libre en una sección anclada a Courses, pero sin content_id.
     */
    @Dado("un nodo de contenido desbloqueado sin material vinculado")
    public void unlockedWithoutMaterial() {
        UUID sectionId = graph.createSection(courseId, new SectionRequest("Unidad HU-42 sin material", 1)).id();
        anchorSection(sectionId, UUID.randomUUID());
        nodeId = graph.createNode(sectionId,
                new NodeRequest(NodeType.CONTENT,"Contenido HU-42 sin material",1,null,true,LivesPolicy.STANDARD,null,null,null,"https://example.com/guia",ResourceType.PDF,null,null,null,null,null,null,null,null,null,null,null,null, null)).id();
    }

    /**
     * Simula la caída de Courses.
     */
    @Dado("Courses está caído")
    public void coursesDown() {
        courses.setUnavailable(true);
    }

    /**
     * Lectura ya registrada del alumno sobre el nodo.
     */
    @Dado("el alumno ya leyó el nodo")
    public void studentAlreadyRead() {
        contentReadings.save(ContentReadingEntity.builder().studentId(studentId).nodeId(nodeId).build());
    }

    /**
     * Material publicado: estado, título, tipo y URL de acceso presentes.
     * @param expected estado esperado
     * @throws Exception si falla la aserción
     */
    @Entonces("el material del detalle está {string} con título, tipo y URL de acceso")
    public void openableMaterial(String expected) throws Exception {
        response.andExpect(jsonPath("$.data.material.status").value(expected))
                .andExpect(jsonPath("$.data.material.title").value("Guía"))
                .andExpect(jsonPath("$.data.material.type").value("FILE"))
                .andExpect(jsonPath("$.data.material.access_url").exists());
    }

    /**
     * Material con estado informado pero sin URL de acceso.
     * @param expected estado esperado
     * @throws Exception si falla la aserción
     */
    @Entonces("el material del detalle está {string} sin URL de acceso")
    public void materialWithoutUrl(String expected) throws Exception {
        response.andExpect(jsonPath("$.data.material.status").value(expected))
                .andExpect(jsonPath("$.data.material.access_url").doesNotExist());
    }

    /**
     * Material no disponible: solo el vínculo y el estado.
     * @throws Exception si falla la aserción
     */
    @Entonces("el material del detalle trae solo el contenido vinculado y el estado")
    public void unavailableMaterialShape() throws Exception {
        response.andExpect(jsonPath("$.data.material.content_id").exists())
                .andExpect(jsonPath("$.data.material.title").doesNotExist())
                .andExpect(jsonPath("$.data.material.type").doesNotExist());
    }

    /**
     * Nodo sin vínculo a material: el bloque no viaja.
     * @throws Exception si falla la aserción
     */
    @Entonces("el detalle no trae bloque de material")
    public void noMaterialBlock() throws Exception {
        response.andExpect(jsonPath("$.data.material").doesNotExist());
    }

    /**
     * La lectura previa del alumno se sigue viendo.
     * @throws Exception si falla la aserción
     */
    @Entonces("la lectura propia sigue registrada")
    public void readingKept() throws Exception {
        response.andExpect(jsonPath("$.data.read_by_me").value(true));
    }

    /**
     * Crea un nodo de contenido vinculado a material de Courses.
     * @param locked si tiene un prerrequisito sin superar
     * @param status estado de publicación del material en Courses
     * @param inCourses si Courses devuelve el material
     * @return el id del nodo
     */
    private UUID materialNode(boolean locked, MaterialPublicationStatus status, boolean inCourses) {
        UUID sectionId = graph.createSection(courseId, new SectionRequest("Unidad HU-42 material", 1)).id();
        UUID courseSectionId = UUID.randomUUID();
        anchorSection(sectionId, courseSectionId);
        UUID node = graph.createNode(sectionId,
                new NodeRequest(NodeType.CONTENT,"Contenido HU-42 material",1,null,true,LivesPolicy.STANDARD,null,null,null,"https://example.com/guia",ResourceType.PDF,null,null,null,null,null,null,null,null,null,null,null,null, null)).id();
        UUID contentId = UUID.randomUUID();
        nodes.findById(node).ifPresent(entity -> {
            entity.setContentId(contentId);
            nodes.save(entity);
        });
        if (locked) {
            graph.addPrerequisite(node, contentNode(courseId, "Previa HU-42 sección", "Previo HU-42"));
        }
        if (inCourses) {
            String url = status == MaterialPublicationStatus.PUBLISHED ? "https://cdn/" + contentId : null;
            courses.add(new CourseMaterial(contentId, courseSectionId, "Guía", "FILE", status, url, null));
        }
        return node;
    }

    /**
     * Ancla la sección a una sección de Courses.
     * @param sectionId sección local
     * @param courseSectionId sección de Courses
     */
    private void anchorSection(UUID sectionId, UUID courseSectionId) {
        sections.findById(sectionId).ifPresent(section -> {
            section.setCourseSectionId(courseSectionId);
            sections.save(section);
        });
    }

    /**
     * Crea sección y nodo de contenido.
     * @param course cohorte
     * @param sectionName nombre de la sección
     * @param nodeName nombre del nodo
     * @return el id del nodo
     */
    private UUID contentNode(UUID course, String sectionName, String nodeName) {
        UUID sectionId = graph.createSection(course, new SectionRequest(sectionName, 1)).id();
        return graph.createNode(sectionId,
                        new NodeRequest(NodeType.CONTENT,nodeName,1,null,true,LivesPolicy.STANDARD,null,null,null,"https://example.com/guia",ResourceType.PDF,null,null,null,null,null,null,null,null,null,null,null,null, null))
                .id();
    }

    /**
     * Arma el GET de detalle.
     * @param course cohorte de la URL
     * @param node nodo de la URL
     * @return el request sin autenticar
     */
    private static MockHttpServletRequestBuilder detail(UUID course, UUID node) {
        return get(API + "/courses/" + course + "/nodes/" + node);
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
