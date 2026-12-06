package com.utn.tpi.roadmap.bddsync;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.graph.model.GraphNode;
import com.utn.tpi.roadmap.graph.repositories.GraphNodeRepository;
import com.utn.tpi.roadmap.graph.sync.GraphSyncMarks;
import com.utn.tpi.roadmap.graph.sync.GraphSyncTrigger;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import com.utn.tpi.roadmap.support.GraphNeo4jContainer;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import com.utn.tpi.roadmap.graph.sync.GraphSyncSchedulingConfig;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pasos de la copia de la estructura a Neo4j (HT-18, T-18.3): el profesor
 * edita por HTTP contra H2 y el disparador copia al Neo4j de Testcontainers.
 */
public class GraphSyncBddSteps {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web con la cadena de seguridad real. */
    @Autowired
    private WebApplicationContext context;

    /** Pertenencia mutable por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Disparador de la copia, que el escenario corre a mano. */
    @Autowired
    private GraphSyncTrigger trigger;

    /** Marcas pendientes. */
    @Autowired
    private GraphSyncMarks marks;

    /** Consultas del módulo graph. */
    @Autowired
    private GraphNodeRepository graphNodes;

    /** Cypher suelto para mirar el grafo. */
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

    /** Hilo de las copias inmediatas, para esperar a que no quede ninguna en curso. */
    @Autowired
    @Qualifier(GraphSyncSchedulingConfig.EXECUTOR)
    private TaskExecutor immediateCopies;

    /** Último reporte de la reconstrucción o la reconciliación (T-18.2). */
    private String report;

    /**
     * Estado fresco por escenario y grafo vacío; sin Docker, se salta.
     */
    @Before
    public void setUp() {
        assumeTrue(GraphNeo4jContainer.dockerAvailable(), "Sin Docker no hay Neo4j de Testcontainers");
        // Una copia del escenario anterior que ya leyó su marca escribiría
        // después de vaciar Neo4j y dejaría temas ajenos a este escenario.
        awaitImmediateCopies();
        GraphNeo4jContainer.emptyGraph(neo4j);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        roadmapId = null;
        report = null;
        ids.clear();
        ownership.setOwner(true);
    }

    /**
     * Una unidad con un tema, creadas por la API del editor.
     * @param unit nombre de la unidad
     * @param topic nombre del tema
     */
    @Dado("una unidad {string} con el tema {string} armada por el profesor")
    public void unitWithTopic(String unit, String topic) throws Exception {
        String section = mvc.perform(post(API + "/courses/" + courseId + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + unit + "\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        ids.put(unit, JsonPath.read(section, "$.data.id"));
        ids.put(topic, createTopic(unit, topic, 1));
        String roadmap = mvc.perform(get(API + "/courses/" + courseId).with(professor()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        roadmapId = UUID.fromString(JsonPath.read(roadmap, "$.data.roadmap_id"));
    }

    /**
     * Otro tema que pide al primero como prerrequisito.
     * @param topic tema nuevo
     * @param unit unidad
     * @param required tema que hay que completar antes
     */
    @Dado("el tema {string} en {string} que pide {string}")
    public void topicRequiring(String topic, String unit, String required) throws Exception {
        ids.put(topic, createTopic(unit, topic, 2));
        mvc.perform(post(API + "/nodes/" + ids.get(topic) + "/prerequisites").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prerequisite_node_id\":\"" + ids.get(required) + "\"}"))
                .andExpect(status().isCreated());
    }

    // Copia la marca del roadmap del escenario, como hace el disparador
    // después del commit. El respaldo programado toma las marcas más viejas
    // primero, y en la suite completa la H2 compartida tiene las de otros tests.

    /**
     * Copia lo pendiente antes de la acción del escenario.
     */
    @Dado("los cambios ya copiados a Neo4j")
    public void alreadyCopied() throws Exception {
        awaitImmediateCopies();
        trigger.syncNow(roadmapId);
    }

    /**
     * Copia la marca pendiente del roadmap del escenario.
     */
    @Cuando("se copian los cambios pendientes a Neo4j")
    public void copyPending() {
        awaitImmediateCopies();
        trigger.syncNow(roadmapId);
    }

    /**
     * Renombra un tema por PATCH.
     * @param topic tema
     * @param name nombre nuevo
     */
    @Cuando("el profesor renombra el tema {string} a {string}")
    public void renameTopic(String topic, String name) throws Exception {
        mvc.perform(patch(API + "/nodes/" + ids.get(topic)).with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isOk());
        ids.put(name, ids.get(topic));
    }

    /**
     * Borra un tema por la API.
     * @param topic tema
     */
    @Cuando("el profesor borra el tema {string}")
    public void deleteTopic(String topic) throws Exception {
        mvc.perform(delete(API + "/nodes/" + ids.get(topic)).with(professor()))
                .andExpect(status().isNoContent());
    }

    /**
     * El tema cuelga de su unidad en Neo4j con el mismo id que en Postgres.
     * @param unit unidad
     * @param topic tema
     */
    @Entonces("en Neo4j la unidad {string} tiene el tema {string} con el mismo id")
    public void neo4jHasTopic(String unit, String topic) {
        long found = neo4j.query("MATCH (:Section {id: $section})-[:HAS_NODE]->(n:Node {id: $node, name: $name}) "
                        + "RETURN count(n)")
                .bindAll(Map.of("section", ids.get(unit), "node", ids.get(topic), "name", topic))
                .fetchAs(Long.class).one().orElseThrow();
        assertEquals(1L, found);
    }

    /**
     * Ningún nodo duplicado por la segunda copia.
     */
    @Entonces("en Neo4j hay un solo tema con el id de {string}")
    public void singleNode(String topic) {
        long nodes = neo4j.query("MATCH (n:Node {id: $id}) RETURN count(n)")
                .bind(ids.get(topic)).to("id").fetchAs(Long.class).one().orElseThrow();
        assertEquals(1L, nodes);
    }

    /**
     * La marca del roadmap se borró al copiar.
     */
    @Entonces("el roadmap ya no tiene cambios pendientes de copiar")
    public void noPendingMark() {
        assertTrue(marks.of(roadmapId).isEmpty());
    }

    /**
     * La regla del tema llega a Neo4j con su prerrequisito.
     * @param topic tema que exige
     * @param required tema exigido
     */
    @Entonces("en Neo4j {string} exige {string}")
    public void neo4jRequires(String topic, String required) {
        assertEquals(java.util.List.of(UUID.fromString(ids.get(required))),
                graphNodes.findRequirementsOf(UUID.fromString(ids.get(topic))).stream()
                        .map(GraphNode::getId).toList());
    }

    /**
     * El tema sigue en Neo4j, con fecha de baja.
     * @param topic tema
     */
    @Entonces("en Neo4j el tema {string} queda dado de baja")
    public void neo4jSoftDeleted(String topic) {
        long deleted = neo4j.query("MATCH (n:Node {id: $id}) WHERE n.deletedAt IS NOT NULL RETURN count(n)")
                .bind(ids.get(topic)).to("id")
                .fetchAs(Long.class).one().orElseThrow();
        assertEquals(1L, deleted);
    }

    /**
     * Se pierde todo lo copiado a Neo4j (T-18.2).
     */
    @Dado("Neo4j quedó vacío")
    public void emptyNeo4j() {
        awaitImmediateCopies();
        GraphNeo4jContainer.emptyGraph(neo4j);
    }

    /**
     * Un tema desaparece de Neo4j sin pasar por Postgres, como un desfase real.
     * @param topic tema
     */
    @Dado("alguien borra a mano el tema {string} de Neo4j")
    public void deleteFromNeo4jOnly(String topic) {
        awaitImmediateCopies();
        neo4j.query("MATCH (n:Node {id: $id}) DETACH DELETE n").bind(ids.get(topic)).to("id").run();
    }

    /**
     * El ADMIN reconstruye Neo4j desde Postgres por la API.
     */
    @Cuando("el ADMIN reconstruye Neo4j desde Postgres")
    public void rebuild() throws Exception {
        awaitImmediateCopies();
        report = adminPost("/admin/graph/rebuild");
    }

    /**
     * El ADMIN compara las dos bases por la API.
     */
    @Cuando("el ADMIN reconcilia Neo4j con Postgres")
    public void reconcile() throws Exception {
        awaitImmediateCopies();
        report = adminPost("/admin/graph/reconcile");
    }

    /**
     * Cuántos temas vigentes tiene en Neo4j el roadmap del escenario.
     * @param topics cantidad esperada
     */
    @Entonces("en Neo4j el roadmap tiene {int} temas")
    public void roadmapTopics(int topics) {
        long found = neo4j.query("MATCH (:Roadmap {id: $id})-[:HAS_SECTION]->()-[:HAS_NODE]->(n:Node) "
                        + "WHERE n.deletedAt IS NULL AND NOT (n.type IN ['START', 'END']) RETURN count(n)")
                .bind(roadmapId.toString()).to("id")
                .fetchAs(Long.class).one().orElseThrow();
        assertEquals(topics, found);
    }

    /**
     * El reporte no trae diferencias ni fallas del roadmap del escenario.
     */
    @Entonces("el reporte no muestra diferencias para el roadmap")
    public void reportMatches() {
        assertTrue(entriesOf("different").isEmpty(), report);
        assertTrue(entriesOf("failures").isEmpty(), report);
    }

    /**
     * El reporte nombra el tema que falta en Neo4j.
     * @param topic tema
     */
    @Entonces("el reporte dice que en Neo4j falta el tema {string}")
    public void reportMissing(String topic) {
        List<Map<String, Object>> different = entriesOf("different");
        assertEquals(1, different.size(), report);
        assertTrue(different.get(0).get("differences").toString().contains("faltan nodos: " + ids.get(topic)),
                report);
    }

    /**
     * La reconciliación dejó la marca para que el respaldo lo vuelva a copiar.
     */
    @Entonces("el roadmap queda marcado para copiarse otra vez")
    public void markedAgain() {
        List<String> marked = JsonPath.read(report, "$.data.marked_again");
        assertTrue(marked.contains(roadmapId.toString()), report);
        assertTrue(marks.of(roadmapId).isPresent());
    }

    // La H2 es compartida con otras suites: la pasada recorre todos sus
    // roadmaps, así que se mira sólo el del escenario.
    private List<Map<String, Object>> entriesOf(String list) {
        return JsonPath.read(report, "$.data." + list + "[?(@.roadmap_id == '" + roadmapId + "')]");
    }

    private String adminPost(String path) throws Exception {
        return mvc.perform(post(API + path).with(request -> {
                    request.addHeader("X-Principal-Type", "user");
                    request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
                    request.addHeader("X-User-Id", UUID.randomUUID().toString());
                    request.addHeader("X-User-Roles", Roles.ADMIN);
                    return request;
                }))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String createTopic(String unit, String topic, int sortOrder) throws Exception {
        String body = mvc.perform(post(API + "/sections/" + ids.get(unit) + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CONTENT\",\"name\":\"" + topic + "\",\"sort_order\":" + sortOrder
                                + ",\"mandatory\":true,\"lives_policy\":\"STANDARD\"}"))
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

    /**
     * Espera a que terminen las copias inmediatas encoladas. Una que leyó la
     * marca antes podría volver a copiar después del paso siguiente. El
     * ejecutor tiene un solo hilo y cola: una tarea vacía espera a todas.
     */
    private void awaitImmediateCopies() {
        try {
            ((AsyncTaskExecutor) immediateCopies).submit(() -> { }).get(1, TimeUnit.MINUTES);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrumpido esperando las copias a Neo4j", interrupted);
        } catch (ExecutionException | TimeoutException failed) {
            throw new IllegalStateException("Las copias a Neo4j no terminaron", failed);
        }
    }
}
