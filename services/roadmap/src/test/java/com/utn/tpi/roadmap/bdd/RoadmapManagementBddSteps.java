package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos de los escenarios de varios roadmaps por curso (HU-57): con el ajuste
 * apagado un segundo roadmap se rechaza, con el ajuste encendido aparece en
 * la lista, y archivarlo lo oculta sin tocar el progreso (DEC-005). Flujo real
 * contra H2 por HTTP. Frases propias: el estado no se comparte entre clases.
 */
public class RoadmapManagementBddSteps {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Editor: crea el principal al dar de alta la primera unidad. */
    @Autowired
    private GraphService graphService;

    /** Pertenencia mutable por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Matrícula y XP total del alumno. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Ledger de XP. */
    @Autowired
    private XpMovementRepository xpMovements;

    /** Nodos completados. */
    @Autowired
    private CompletedNodeRepository completedNodes;

    /** Cliente HTTP de mentira. */
    private MockMvc mvc;

    /** Curso del escenario. */
    private UUID courseId;

    /** Profesor del escenario. */
    private UUID professorId;

    /** Última respuesta. */
    private ResultActions response;

    /** Roadmap creado en el escenario. */
    private String roadmapId;

    /** Alumno del escenario. */
    private UUID studentId;

    /** Nodo que completó el alumno. */
    private UUID nodeId;

    /**
     * Estado fresco por escenario.
     */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        response = null;
        roadmapId = null;
        studentId = UUID.randomUUID();
        nodeId = null;
    }

    /**
     * Profesor dueño de un curso cuyo principal nació con la primera unidad.
     */
    @Dado("un profesor dueño de un curso que ya tiene su roadmap principal")
    public void ownerOfACourseWithItsPrimary() {
        ownership.setOwner(true);
        graphService.createSection(courseId, new SectionRequest("Unidad 1", 1));
    }

    /**
     * Ajuste de varios roadmaps apagado.
     * @throws Exception si falla el pedido
     */
    @Dado("el curso no tiene habilitados varios roadmaps")
    public void multipleRoadmapsOff() throws Exception {
        setMultipleRoadmaps(false);
    }

    /**
     * Ajuste de varios roadmaps encendido.
     * @throws Exception si falla el pedido
     */
    @Dado("el curso tiene habilitados varios roadmaps")
    public void multipleRoadmapsOn() throws Exception {
        setMultipleRoadmaps(true);
    }

    /**
     * Alta de un roadmap.
     * @param name nombre pedido
     * @throws Exception si falla el pedido
     */
    @Cuando("creo el roadmap {string}")
    public void createRoadmap(String name) throws Exception {
        response = send(post(API + "/courses/" + courseId + "/roadmaps")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\"}"));
    }

    /**
     * Roadmap con una unidad y un nodo que un alumno inscripto completó,
     * ganando XP en ese roadmap.
     * @param name nombre del roadmap
     * @param xp XP ganado
     * @throws Exception si falla el pedido
     */
    @Dado("el roadmap {string} con un alumno que completó un nodo y ganó {int} XP en él")
    public void roadmapWithProgress(String name, int xp) throws Exception {
        createRoadmap(name);
        roadmapId = JsonPath.read(response.andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.data.roadmap_id");
        RoadmapRef ref = new RoadmapRef(courseId, UUID.fromString(roadmapId), true);
        UUID sectionId = graphService.createSection(ref, new SectionRequest("Ejercicios", 1)).id();
        nodeId = graphService.createNode(sectionId, new NodeRequest(NodeType.CONTENT,"Lectura",1,null,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(courseId);
        enrollment.setStudentId(studentId);
        enrollment.setActive(true);
        enrollment.setTotalXp(xp);
        studentCourses.save(enrollment);
        completedNodes.save(CompletedNodeEntity.builder().studentId(studentId).nodeId(nodeId).build());
        xpMovements.save(XpMovementEntity.builder().eventId(UUID.randomUUID()).courseCohortId(courseId)
                .studentId(studentId).challengeId(UUID.randomUUID()).sectionId(sectionId)
                .roadmapId(UUID.fromString(roadmapId)).xp(xp).recordedAt(Instant.now()).build());
    }

    /**
     * Archiva el roadmap del escenario.
     * @param name nombre del roadmap (el creado en el escenario)
     * @throws Exception si falla el pedido
     */
    @Cuando("archivo el roadmap {string}")
    public void archiveRoadmap(String name) throws Exception {
        response = send(post(API + "/roadmaps/" + roadmapId + "/archive")).andExpect(status().isNoContent());
    }

    /**
     * 404 al pedirlo por id, también para el alumno.
     * @throws Exception si falla el pedido
     */
    @Entonces("el roadmap archivado ya no se ve")
    public void archivedIsHidden() throws Exception {
        send(get(API + "/roadmaps/" + roadmapId)).andExpect(status().isNotFound());
        mvc.perform(get(API + "/roadmaps/" + roadmapId)
                .header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganization.ID.toString())
                .header("X-User-Id", studentId.toString())
                .header("X-User-Roles", Roles.STUDENT))
                .andExpect(status().isNotFound());
    }

    /**
     * XP total, ledger y completado intactos.
     * @param xp XP esperado
     */
    @Entonces("el alumno conserva en la base sus {int} XP y el nodo completado")
    public void progressIsKept(int xp) {
        assertEquals(xp, studentCourses.findByCourseCohortIdAndStudentId(courseId, studentId)
                .orElseThrow().getTotalXp());
        assertEquals(xp, xpMovements.findByStudentIdAndCourseCohortId(studentId, courseId,
                Pageable.unpaged()).stream()
                .mapToLong(XpMovementEntity::getXp).sum());
        assertTrue(completedNodes.existsByStudentIdAndNodeId(studentId, nodeId));
    }

    /**
     * 409 con el mensaje que explica cómo habilitarlo.
     * @throws Exception si falla la lectura
     */
    @Entonces("la creación se rechaza con 409 y un mensaje que pide habilitar varios roadmaps")
    public void rejectedForTheSetting() throws Exception {
        response.andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("El curso " + courseId + " admite un solo roadmap: "
                        + "habilitá varios roadmaps en los ajustes del curso para crear otro."));
    }

    /**
     * 201, no principal.
     * @throws Exception si falla la lectura
     */
    @Entonces("el roadmap se crea sin ser el principal")
    public void createdAsSecondary() throws Exception {
        response.andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.is_primary").value(false));
    }

    /**
     * La lista tiene un solo roadmap.
     * @param name nombre esperado
     * @throws Exception si falla el pedido
     */
    @Entonces("la lista de roadmaps del curso tiene solo {string}")
    public void listHasOnly(String name) throws Exception {
        list().andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].name").value(name));
    }

    /**
     * La lista tiene el principal primero y el nuevo después.
     * @param primary nombre del principal
     * @param other nombre del otro
     * @throws Exception si falla el pedido
     */
    @Entonces("la lista de roadmaps del curso tiene {string} y {string}")
    public void listHasBoth(String primary, String other) throws Exception {
        list().andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].name").value(primary))
                .andExpect(jsonPath("$.data[0].is_primary").value(true))
                .andExpect(jsonPath("$.data[1].name").value(other));
    }

    private void setMultipleRoadmaps(boolean allowed) throws Exception {
        send(put(API + "/courses/" + courseId + "/settings")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"multiple_roadmaps_allowed\":" + allowed + "}"))
                .andExpect(status().isOk());
    }

    private ResultActions list() throws Exception {
        return send(get(API + "/courses/" + courseId + "/roadmaps")).andExpect(status().isOk());
    }

    private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request
                .header("X-Principal-Type", "user").header("X-Organization-Id", TestOrganization.ID.toString())
                .header("X-User-Id", professorId.toString())
                .header("X-User-Roles", Roles.COURSE_PROFESSOR));
    }
}
