package com.utn.tpi.roadmap.bdd;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import com.utn.tpi.roadmap.support.TestOrganization;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos del alta de un nodo no disponible ({@code "available": false} en el cuerpo): el nodo
 * de un desafío en borrador nace no iniciable, con sus prerrequisitos, en un
 * solo pedido. Flujo real contra H2 por HTTP, con dobles fijos de Motor y
 * pertenencia (los activa «un profesor dueño de la cohorte»).
 */
public class NodeCreateAvailabilityBddSteps {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Campo del cuerpo que pide el nodo no disponible. */
    private static final String UNAVAILABLE = ",\"available\":false";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Catálogo del Motor mutable por escenario. */
    @Autowired
    private FixedMotorCatalogClient motorCatalog;

    /** Cliente HTTP de mentira. */
    private MockMvc mvc;

    /** Cohorte del escenario. */
    private UUID courseId;

    /** Profesor del escenario. */
    private UUID professorId;

    /** Unidad donde se agregan los nodos. */
    private String sectionId;

    /** Nodos creados, por nombre. */
    private final Map<String, String> nodeIds = new HashMap<>();

    /** Desafío de cada nodo, por nombre: la edición vuelve a mandarlo. */
    private final Map<String, UUID> challengeIds = new HashMap<>();

    /** Respuesta del último alta. */
    private ResultActions response;

    /**
     * Estado fresco por escenario.
     */
    @Before
    public void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        sectionId = null;
        nodeIds.clear();
        challengeIds.clear();
        response = null;
    }

    /**
     * Una unidad vacía en el roadmap principal del curso.
     */
    @Dado("una unidad del roadmap para agregar desafíos")
    public void aUnit() throws Exception {
        String body = mvc.perform(post(API + "/courses/" + courseId + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Unidad\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        sectionId = JsonPath.read(body, "$.data.id");
    }

    /**
     * Un nodo disponible creado antes del escenario.
     * @param name nombre del nodo
     */
    @Dado("la unidad ya tiene el nodo {string}")
    public void unitHasNode(String name) throws Exception {
        remember(name, createNode(name, ""));
    }

    /**
     * Un nodo creado no disponible antes del escenario.
     * @param name nombre del nodo
     */
    @Dado("la unidad tiene el nodo no disponible {string}")
    public void unitHasUnavailableNode(String name) throws Exception {
        remember(name, createNode(name, UNAVAILABLE));
    }

    /**
     * Alta sin el campo de disponibilidad.
     * @param name nombre del nodo
     */
    @Cuando("agrego a la unidad el nodo {string} sin indicar su disponibilidad")
    public void addWithoutAvailability(String name) throws Exception {
        response = createNode(name, "");
    }

    /**
     * Alta pidiendo que el nodo nazca no disponible.
     * @param name nombre del nodo
     */
    @Cuando("agrego a la unidad el nodo {string} pidiendo que nazca no disponible")
    public void addUnavailable(String name) throws Exception {
        response = createNode(name, UNAVAILABLE);
    }

    /**
     * Alta no disponible que además trae su regla inicial.
     * @param name nombre del nodo
     * @param required nodo que tiene que completarse antes
     */
    @Cuando("agrego a la unidad el nodo {string} que requiere {string}, pidiendo que nazca no disponible")
    public void addUnavailableWithPrerequisite(String name, String required) throws Exception {
        String rule = ",\"prerequisite_mode\":\"AND\",\"prerequisite_node_ids\":[\"" + nodeIds.get(required) + "\"]";
        response = createNode(name, rule + UNAVAILABLE);
    }

    /**
     * Alta con un valor de disponibilidad cualquiera.
     * @param name nombre del nodo
     * @param value valor del campo, enviado como texto
     */
    @Cuando("agrego a la unidad el nodo {string} con la disponibilidad {string}")
    public void addWithAvailability(String name, String value) throws Exception {
        response = createNode(name, ",\"available\":\"" + value + "\"");
    }

    /**
     * Edita el nombre del nodo con PUT, sin tocar su disponibilidad.
     * @param name nombre actual
     * @param newName nombre nuevo
     */
    @Cuando("cambio el nombre del nodo {string} a {string}")
    public void rename(String name, String newName) throws Exception {
        edit(name, newName, "");
    }

    /**
     * Edita el nodo con PUT mandando también {@code "available": false}.
     * @param name nombre del nodo
     */
    @Cuando("edito el nodo {string} mandando que no esté disponible")
    public void editAskingUnavailable(String name) throws Exception {
        edit(name, name, UNAVAILABLE);
    }

    /**
     * Habilita el nodo con su endpoint de disponibilidad.
     * @param name nombre del nodo
     */
    @Cuando("habilito el nodo {string}")
    public void enable(String name) throws Exception {
        mvc.perform(patch(API + "/nodes/" + nodeIds.get(name) + "/availability").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":true}"))
                .andExpect(status().isOk());
    }

    /**
     * El alta respondió el estado esperado.
     * @param expected estado HTTP
     */
    @Entonces("el alta responde {int}")
    public void createResponds(int expected) throws Exception {
        response.andExpect(status().is(expected));
    }

    /**
     * El roadmap muestra el nodo disponible.
     * @param name nombre del nodo
     */
    @Entonces("el nodo {string} figura disponible en el roadmap")
    public void nodeIsAvailable(String name) throws Exception {
        assertEquals(List.of(true), field(name, "available"));
    }

    /**
     * El roadmap muestra el nodo no disponible.
     * @param name nombre del nodo
     */
    @Entonces("el nodo {string} figura no disponible en el roadmap")
    public void nodeIsUnavailable(String name) throws Exception {
        assertEquals(List.of(false), field(name, "available"));
    }

    /**
     * El nodo exige completar el otro antes de iniciarse.
     * @param name nombre del nodo
     * @param required nodo requerido
     */
    @Entonces("el nodo {string} exige completar {string}")
    public void nodeRequires(String name, String required) throws Exception {
        assertEquals(List.of(List.of(nodeIds.get(required))), field(name, "prerequisite_node_ids"));
    }

    /**
     * El alta rechazada no dejó el nodo en la unidad.
     * @param name nombre del nodo
     */
    @Entonces("la unidad no tiene el nodo {string}")
    public void unitLacksNode(String name) throws Exception {
        List<Object> found = JsonPath.read(roadmap(), "$.data.sections[*].nodes[?(@.name == '" + name + "')]");
        assertTrue(found.isEmpty());
    }

    private ResultActions createNode(String name, String extraFields) throws Exception {
        UUID challenge = UUID.randomUUID();
        challengeIds.put(name, challenge);
        motorCatalog.publish(challenge, NodeType.THEORETICAL_CHALLENGE, professorId);
        ResultActions created = mvc.perform(post(API + "/sections/" + sectionId + "/nodes")
                .with(professor()).contentType(MediaType.APPLICATION_JSON)
                .content(body(name, challenge, extraFields)));
        if (created.andReturn().getResponse().getStatus() == 201) {
            remember(name, created);
        }
        return created;
    }

    private void edit(String name, String newName, String extraFields) throws Exception {
        UUID challenge = challengeIds.get(name);
        motorCatalog.publish(challenge, NodeType.THEORETICAL_CHALLENGE, professorId);
        mvc.perform(put(API + "/nodes/" + nodeIds.get(name)).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(body(newName, challenge, extraFields)))
                .andExpect(status().isOk());
        nodeIds.put(newName, nodeIds.get(name));
    }

    private void remember(String name, ResultActions created) throws Exception {
        nodeIds.put(name, JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.data.id"));
    }

    private List<Object> field(String name, String field) throws Exception {
        return JsonPath.read(roadmap(), "$.data.sections[*].nodes[?(@.id == '" + nodeIds.get(name) + "')]."
                + field);
    }

    private String roadmap() throws Exception {
        return mvc.perform(get(API + "/courses/" + courseId).with(professor()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static String body(String name, UUID challenge, String extraFields) {
        return "{\"type\":\"THEORETICAL_CHALLENGE\",\"name\":\"" + name + "\",\"sort_order\":1,"
                + "\"challenge_id\":\"" + challenge + "\",\"mandatory\":true,"
                + "\"lives_policy\":\"STANDARD\"" + extraFields + "}";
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
