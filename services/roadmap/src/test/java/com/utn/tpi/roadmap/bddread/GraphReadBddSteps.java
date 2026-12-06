package com.utn.tpi.roadmap.bddread;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.graph.sync.GraphSyncTrigger;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import com.utn.tpi.roadmap.support.GraphNeo4jContainer;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.TypedRelationFixtures.relationJson;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos de la lectura desde Neo4j (HT-18, T-18.6): el profesor edita y lee
 * por HTTP; los escenarios tocan Neo4j a mano para saber de dónde salió.
 */
public class GraphReadBddSteps {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Pertenencia mutable por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Copia de un roadmap a Neo4j, que el escenario corre a mano. */
    @Autowired
    private GraphSyncTrigger trigger;

    /** Cypher suelto para mirar y romper el grafo. */
    @Autowired
    private Neo4jClient neo4j;

    /** Cliente HTTP de prueba. */
    private MockMvc mvc;

    /** Cohorte del escenario. */
    private UUID courseId;

    /** Profesor del escenario. */
    private UUID professorId;

    /** Roadmap principal de la cohorte. */
    private UUID roadmapId;

    /** Unidades y temas por nombre. */
    private final Map<String, String> ids = new HashMap<>();

    /** Última respuesta que pidió el profesor. */
    private String response;

    /**
     * Estado fresco por escenario y grafo vacío; sin Docker, se salta.
     */
    @Before
    public void setUp() {
        assumeTrue(GraphNeo4jContainer.dockerAvailable(), "Sin Docker no hay Neo4j de Testcontainers");
        GraphNeo4jContainer.emptyGraph(neo4j);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        ids.clear();
        response = null;
        ownership.setOwner(true);
    }

    /**
     * Una unidad con dos temas, creados por la API del editor.
     * @param unit nombre de la unidad
     * @param first primer tema
     * @param second segundo tema
     */
    @Dado("una unidad {string} con los temas {string} y {string} armada por el profesor")
    public void unitWithTopics(String unit, String first, String second) throws Exception {
        String section = mvc.perform(post(API + "/courses/" + courseId + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + unit + "\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        ids.put(unit, JsonPath.read(section, "$.data.id"));
        ids.put(first, createTopic(unit, first, 1));
        ids.put(second, createTopic(unit, second, 2));
        String roadmap = mvc.perform(get(API + "/courses/" + courseId).with(professor()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        roadmapId = UUID.fromString(JsonPath.read(roadmap, "$.data.roadmap_id"));
    }

    /**
     * Una relación informativa entre dos temas.
     * @param source tema de origen
     * @param target tema de destino
     */
    @Dado("el tema {string} está relacionado con {string}")
    public void related(String source, String target) throws Exception {
        mvc.perform(post(API + "/roadmaps/" + roadmapId + "/relations").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(relationJson(UUID.fromString(ids.get(source)), UUID.fromString(ids.get(target)),
                                "related_to")))
                .andExpect(status().isCreated());
    }

    /**
     * Copia lo pendiente: sin copias inmediatas, es la única copia.
     */
    @Dado("los cambios ya copiados a Neo4j")
    public void copied() {
        trigger.syncNow(roadmapId);
    }

    /**
     * Un tema desaparece sólo de Neo4j: si no se ve, la respuesta salió de ahí.
     * @param topic tema
     */
    @Cuando("alguien borra a mano el tema {string} sólo en Neo4j")
    public void removeTopicFromNeo4j(String topic) {
        neo4j.query("MATCH (n:Node {id: $id}) DETACH DELETE n").bind(ids.get(topic)).to("id").run();
    }

    /**
     * La relación informativa desaparece sólo de Neo4j.
     */
    @Cuando("alguien borra a mano en Neo4j la relación entre los temas")
    public void removeRelationFromNeo4j() {
        neo4j.query("MATCH ()-[relation:RELATED_TO]->() DELETE relation").run();
    }

    /**
     * Se pierde todo lo copiado a Neo4j.
     */
    @Cuando("Neo4j queda vacío")
    public void emptyNeo4j() {
        GraphNeo4jContainer.emptyGraph(neo4j);
    }

    /**
     * El profesor despublica un tema; la copia no sale hasta que se pida.
     * @param topic tema
     */
    @Cuando("el profesor deja sin publicar el tema {string}")
    public void unpublish(String topic) throws Exception {
        mvc.perform(patch(API + "/nodes/" + ids.get(topic) + "/availability").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"available\":false}"))
                .andExpect(status().isOk());
    }

    /**
     * El profesor pide el roadmap.
     */
    @Cuando("el profesor pide el roadmap")
    public void readRoadmap() throws Exception {
        response = mvc.perform(get(API + "/roadmaps/" + roadmapId).with(professor()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /**
     * Lo mismo, dicho para el escenario de la edición sin copiar.
     */
    @Cuando("el profesor pide el roadmap antes de que se copie el cambio")
    public void readRoadmapBeforeTheCopy() throws Exception {
        readRoadmap();
    }

    /**
     * El profesor pide las relaciones del roadmap.
     */
    @Cuando("el profesor pide las relaciones del roadmap")
    public void readRelations() throws Exception {
        response = mvc.perform(get(API + "/roadmaps/" + roadmapId + "/relations").with(professor()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /**
     * La respuesta trae el tema dentro de su unidad.
     * @param unit unidad
     * @param topic tema
     */
    @Entonces("ve la unidad {string} con el tema {string}")
    public void seesTopic(String unit, String topic) {
        List<String> names = JsonPath.read(response, "$.data.sections[?(@.name == '" + unit + "')].nodes[*].name");
        assertTrue(names.contains(topic), response);
    }

    /**
     * La respuesta no trae el tema.
     * @param topic tema
     */
    @Entonces("no ve el tema {string}")
    public void doesNotSeeTopic(String topic) {
        List<String> found = JsonPath.read(response, "$.data.sections[*].nodes[?(@.id == '" + ids.get(topic)
                + "')].id");
        assertTrue(found.isEmpty(), response);
    }

    /**
     * El tema llega despublicado en la respuesta.
     * @param topic tema
     */
    @Entonces("ve el tema {string} sin publicar")
    public void seesUnpublished(String topic) {
        List<Boolean> available = JsonPath.read(response, "$.data.sections[*].nodes[?(@.id == '"
                + ids.get(topic) + "')].available");
        assertEquals(List.of(false), available, response);
    }

    /**
     * Neo4j todavía tiene el dato viejo: la respuesta salió de Postgres.
     * @param topic tema
     */
    @Entonces("en Neo4j el tema {string} sigue publicado")
    public void stillPublishedInNeo4j(String topic) {
        Boolean available = neo4j.query("MATCH (n:Node {id: $id}) RETURN n.available")
                .bind(ids.get(topic)).to("id").fetchAs(Boolean.class).one().orElseThrow();
        assertTrue(available);
    }

    /**
     * El listado no trae relaciones informativas.
     */
    @Entonces("no ve ninguna relación informativa")
    public void noInformativeRelations() {
        List<String> informative = JsonPath.read(response, "$.data[?(@.relation_type != 'requires')].id");
        assertTrue(informative.isEmpty(), response);
    }

    private String createTopic(String unit, String topic, int sortOrder) throws Exception {
        String body = mvc.perform(post(API + "/sections/" + ids.get(unit) + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CONTENT\",\"name\":\"" + topic + "\",\"sort_order\":" + sortOrder
                                + ",\"mandatory\":true,\"lives_policy\":\"STANDARD\","
                                + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    /**
     * Headers que inyecta el Gateway para el profesor.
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
