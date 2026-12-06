package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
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

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos de los escenarios del bioma de la sección (RF-CUR-04): elegirlo del catálogo y que
 * vuelva al reabrir el roadmap, rechazar uno fuera del catálogo, que renombrar no lo pise y
 * que cambiarlo no toque el progreso ni el XP del alumno (HU-52: el bioma es solo visual).
 * Flujo real contra H2 por HTTP. Frases propias: el estado no se comparte entre clases de steps.
 */
public class SectionBiomeBddSteps {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Pertenencia mutable por escenario (ya la setea "un profesor dueño de la cohorte"). */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Estado del alumno en el curso (matrícula y XP). */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Cliente HTTP de mentira. */
    private MockMvc mvc;

    /** Cohorte del escenario. */
    private UUID courseId;

    /** Profesor del escenario. */
    private UUID professorId;

    /** Sección del escenario. */
    private String sectionId;

    /** Alumno del escenario. */
    private UUID studentId;

    /** XP del alumno antes de cambiar el bioma. */
    private Number xpBefore;

    /** Estado de cada nodo antes de cambiar el bioma. */
    private List<Map<String, Object>> nodesBefore;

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
        studentId = UUID.randomUUID();
        xpBefore = null;
        nodesBefore = null;
        sectionId = null;
        response = null;
        ownership.setOwner(true);
    }

    /**
     * Una sección sin bioma elegido (pradera en el front).
     */
    @Dado("una sección sin bioma elegido")
    public void sectionWithoutBiome() throws Exception {
        sectionId = createSection("null");
    }

    /**
     * Una sección creada con un bioma.
     * @param biome bioma pedido
     */
    @Dado("una sección con el bioma {word}")
    public void sectionWithBiome(String biome) throws Exception {
        sectionId = createSection("\"" + upper(biome) + "\"");
    }

    /**
     * Un alumno matriculado con XP que leyó uno de los dos contenidos de la sección:
     * queda un nodo completado y otro sin leer. Guarda su progreso para comparar después.
     * @param xp XP total del alumno en el curso
     */
    @Dado("un alumno con {int} XP que ya leyó un contenido de la sección")
    public void studentWithProgress(int xp) throws Exception {
        String readNodeId = createContentNode(1);
        createContentNode(2);
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setTotalXp(xp);
        studentCourses.save(state);
        mvc.perform(post(API + "/nodes/" + readNodeId + "/read").with(student()))
                .andExpect(status().isOk());

        String progress = studentProgress();
        xpBefore = JsonPath.read(progress, "$.data.xp_total");
        nodesBefore = JsonPath.read(progress, "$.data.nodes");
        List<String> statuses = JsonPath.read(progress, "$.data.nodes[*].status");
        assertTrue(statuses.stream().anyMatch("completed"::equalsIgnoreCase),
                "el alumno debe tener un nodo completado antes de cambiar el bioma");
    }

    /**
     * Le elijo un bioma por PATCH (del catálogo o no, según el escenario).
     * @param biome bioma pedido
     */
    @Cuando("le elijo el bioma {word} a la sección")
    public void chooseBiome(String biome) throws Exception {
        response = mvc.perform(patch(API + "/sections/" + sectionId).with(professor())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"biome\":\"" + upper(biome) + "\"}"));
    }

    /**
     * Renombro la sección por PATCH, sin mandar el bioma.
     * @param name nombre nuevo
     */
    @Cuando("renombro la sección a {string}")
    public void renameSection(String name) throws Exception {
        response = mvc.perform(patch(API + "/sections/" + sectionId).with(professor())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\"}"));
    }

    /**
     * La sección queda con el bioma esperado.
     * @param biome bioma esperado
     */
    @Entonces("la sección queda con el bioma {word}")
    public void sectionHasBiome(String biome) throws Exception {
        response.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.biome").value(upper(biome)));
    }

    /**
     * El grafo que lee el front (al reabrir el roadmap) trae el bioma.
     * @param biome bioma esperado
     */
    @Entonces("al reabrir el roadmap la sección sigue con el bioma {word}")
    public void roadmapKeepsBiome(String biome) throws Exception {
        mvc.perform(get(API + "/courses/" + courseId).with(professor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].biome").value(upper(biome)));
    }

    /**
     * El bioma pedido se rechaza con 400.
     */
    @Entonces("el bioma se rechaza con 400")
    public void biomeRejected() throws Exception {
        response.andExpect(status().isBadRequest());
    }

    /**
     * La sección sigue sin bioma elegido.
     */
    @Entonces("la sección sigue sin bioma elegido")
    public void sectionStillWithoutBiome() throws Exception {
        mvc.perform(get(API + "/courses/" + courseId).with(professor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].biome").doesNotExist());
    }

    /**
     * El progreso del alumno es idéntico al de antes de cambiar el bioma.
     */
    @Entonces("el alumno conserva el estado de cada nodo y su XP")
    public void studentKeepsProgress() throws Exception {
        String progress = studentProgress();
        Number xpAfter = JsonPath.read(progress, "$.data.xp_total");
        List<Map<String, Object>> nodesAfter = JsonPath.read(progress, "$.data.nodes");
        assertEquals(xpBefore.longValue(), xpAfter.longValue());
        assertEquals(nodesBefore, nodesAfter);
    }

    private String studentProgress() throws Exception {
        return mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/progress")
                        .with(student()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String createContentNode(int sortOrder) throws Exception {
        String body = mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CONTENT\",\"name\":\"Lectura-" + sortOrder
                                + "\",\"sort_order\":" + sortOrder
                                + ",\"mandatory\":true,\"lives_policy\":\"STANDARD\","
                                + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String createSection(String biomeJson) throws Exception {
        String body = mvc.perform(post(API + "/courses/" + courseId + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unidad\",\"sort_order\":1,\"biome\":" + biomeJson + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private static String upper(String value) {
        return value.toUpperCase(Locale.ROOT);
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

    /**
     * Headers del alumno del escenario.
     * @return post-procesador del request
     */
    private RequestPostProcessor student() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", studentId.toString());
            request.addHeader("X-User-Roles", Roles.STUDENT);
            return request;
        };
    }
}
