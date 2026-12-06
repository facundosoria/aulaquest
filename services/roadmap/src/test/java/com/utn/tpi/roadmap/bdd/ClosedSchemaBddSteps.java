package com.utn.tpi.roadmap.bdd;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.graph.testing.ClosedSchemaFixtures;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos del esquema cerrado (HT-18, T-18.7, DEC-018): lo personalizable se
 * guarda; un campo libre o un tipo fuera del catálogo se rechaza sin cambiar
 * nada. Flujo real contra H2 por HTTP.
 */
public class ClosedSchemaBddSteps {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Pertenencia mutable por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Cliente HTTP de prueba. */
    private MockMvc mvc;

    /** Cohorte del escenario. */
    private UUID courseId;

    /** Profesor del escenario. */
    private UUID professorId;

    /** Unidad del escenario. */
    private String unitId;

    /** Tema del escenario. */
    private String topicId;

    /** Tema tal como quedó al crearlo, para ver que no cambió. */
    private Map<String, Object> topicBefore;

    /** Cantidad de nodos de la unidad antes del pedido. */
    private int nodesBefore;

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
        response = null;
        ownership.setOwner(true);
    }

    /**
     * Una unidad con un tema de lectura, creada por HTTP.
     * @param unit nombre de la unidad
     * @param topic nombre del tema
     */
    @Dado("la unidad {string} con el tema {string} en el editor")
    public void unitWithTopic(String unit, String topic) throws Exception {
        String created = mvc.perform(json(post(API + "/courses/" + courseId + "/sections"),
                        "{\"name\":\"" + unit + "\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        unitId = JsonPath.read(created, "$.data.id");
        String node = mvc.perform(json(post(API + "/sections/" + unitId + "/nodes"),
                        ClosedSchemaFixtures.NODE_REQUEST.replace("Variables", topic)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        topicId = JsonPath.read(node, "$.data.id");
        topicBefore = topic();
        nodesBefore = nodes().size();
    }

    /**
     * Edición con sólo campos personalizables.
     * @param topic tema que se edita
     * @param name nombre nuevo
     * @param description descripción nueva
     */
    @Cuando("el profesor cambia el tema {string} a {string} con la descripción {string}")
    public void personalize(String topic, String name, String description) throws Exception {
        response = mvc.perform(json(patch(API + "/nodes/" + topicId),
                "{\"name\":\"" + name + "\",\"description\":\"" + description + "\"}"));
    }

    /**
     * Edición que suma un campo que no es del modelo.
     * @param topic tema que se edita
     * @param field campo libre
     */
    @Cuando("el profesor manda el tema {string} con el campo libre {string}")
    public void sendFreeFieldInTopic(String topic, String field) throws Exception {
        String body = ClosedSchemaFixtures.withField("{\"name\":\"" + topic + " editado\"}", field, "\"rojo\"");
        response = mvc.perform(json(patch(API + "/nodes/" + topicId), body));
    }

    /**
     * Alta de un nodo con un tipo inventado.
     * @param unit unidad donde se crea
     * @param type tipo pedido
     */
    @Cuando("el profesor crea en {string} un nodo de tipo {string}")
    public void createWithType(String unit, String type) throws Exception {
        response = mvc.perform(json(post(API + "/sections/" + unitId + "/nodes"),
                ClosedSchemaFixtures.NODE_REQUEST.replace("CONTENT", type).replace("Variables", "Jefe final")));
    }

    /**
     * Renombre de la unidad con un campo de más.
     * @param unit unidad
     * @param field campo libre
     */
    @Cuando("el profesor renombra la unidad {string} con el campo libre {string}")
    public void renameUnitWithFreeField(String unit, String field) throws Exception {
        String body = ClosedSchemaFixtures.withField("{\"name\":\"" + unit + " 2\"}", field, "[\"java\"]");
        response = mvc.perform(json(patch(API + "/sections/" + unitId), body));
    }

    /**
     * El editor guardó el cambio.
     */
    @Entonces("el editor acepta el cambio")
    public void accepted() throws Exception {
        response.andExpect(status().isOk());
    }

    /**
     * El editor rechazó el pedido con el código esperado.
     * @param httpStatus estado HTTP
     * @param code código del Problem Details
     */
    @Entonces("el editor rechaza el pedido con {int} y el código {word}")
    public void rejected(int httpStatus, String code) throws Exception {
        response.andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.code").value(code));
    }

    /**
     * El error dice qué campo sobra.
     * @param field campo libre
     */
    @Entonces("el error nombra el campo {string}")
    public void namesTheField(String field) throws Exception {
        response.andExpect(jsonPath("$.params.property").value(field));
    }

    /**
     * El tema quedó con lo que se le pidió.
     * @param unit unidad
     * @param name nombre esperado
     * @param description descripción esperada
     */
    @Entonces("la unidad {string} tiene el tema {string} con la descripción {string}")
    public void topicHas(String unit, String name, String description) throws Exception {
        Map<String, Object> topic = topic();
        assertEquals(name, topic.get("name"));
        assertEquals(description, topic.get("description"));
    }

    /**
     * El pedido rechazado no tocó el tema.
     * @param topic tema
     */
    @Entonces("el tema {string} sigue igual")
    public void topicUnchanged(String topic) throws Exception {
        assertEquals(topicBefore, topic());
    }

    /**
     * El pedido rechazado no creó ningún nodo.
     * @param unit unidad
     */
    @Entonces("la unidad {string} no suma nodos")
    public void noNewNodes(String unit) throws Exception {
        assertEquals(nodesBefore, nodes().size());
    }

    /**
     * El pedido rechazado no renombró la unidad.
     * @param unit nombre original
     */
    @Entonces("la unidad {string} conserva su nombre")
    public void unitKeepsName(String unit) throws Exception {
        List<String> names = JsonPath.read(roadmap(), "$.data.sections[?(@.id == '" + unitId + "')].name");
        assertEquals(List.of(unit), names);
    }

    private Map<String, Object> topic() throws Exception {
        return nodes().stream().filter(node -> topicId.equals(node.get("id"))).findFirst().orElseThrow();
    }

    private List<Map<String, Object>> nodes() throws Exception {
        List<List<Map<String, Object>>> matches = JsonPath.read(roadmap(),
                "$.data.sections[?(@.id == '" + unitId + "')].nodes");
        return matches.get(0);
    }

    private String roadmap() throws Exception {
        return mvc.perform(get(API + "/courses/" + courseId).with(professor()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.with(professor()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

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
