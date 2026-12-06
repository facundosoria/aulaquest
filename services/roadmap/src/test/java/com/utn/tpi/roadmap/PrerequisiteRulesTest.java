package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.services.PrerequisiteEditor;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-13, T-13.1: {@code PATCH /nodes/{id}/rules} guarda el modo AND/OR y la lista completa de
 * prerrequisitos. Cubre el guardado y la regla efectiva, el reemplazo de las aristas anteriores,
 * volver a agregar una arista dada de baja, la lista vacía, el ciclo y el autociclo (409), el
 * prerrequisito inexistente o de otro curso (400), el permiso y que un rechazo no cambia nada.
 */
@SpringBootTest
class PrerequisiteRulesTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private NodePrerequisiteRepository prerequisites;

    @Autowired
    private NodeRepository nodes;

    /** Editor real, para reproducir la carrera sin pasar por HTTP. */
    @Autowired
    private PrerequisiteEditor editor;

    /** Transacción de la conversión que retiene el lock del roadmap. */
    @Autowired
    private TransactionTemplate transactions;

    /** Escritura directa, para dejar hojas viejas en un árbol de reglas. */
    @Autowired
    private JdbcTemplate jdbc;

    /** Lock del roadmap, el mismo que toma el editor. */
    @Autowired
    private RoadmapRepository roadmaps;

    /** Cuánto retiene el lock la conversión: lo bastante para que la petición llegue a esperarlo. */
    private static final long CONVERSION_HOLD_MILLIS = 500;

    /** Tope para cada espera entre hilos. */
    private static final long LOCK_WAIT_SECONDS = 10;

    private MockMvc mvc;

    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Catálogo del Motor, simulado: todo desafío es del profesor y está publicado. */
    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private String section;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
    }

    @Test
    void savesTheModeAndThePrerequisitesAndAnswersTheEffectiveRule() throws Exception {
        String a = newNode(course);
        String b = newNode(course);
        String c = newNode(course);

        mvc.perform(rules(c, "OR", a, b))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.node_id").value(c))
                .andExpect(jsonPath("$.data.mode").value("OR"))
                .andExpect(jsonPath("$.data.prerequisite_node_ids[0]").value(a))
                .andExpect(jsonPath("$.data.prerequisite_node_ids[1]").value(b));

        assertEquals(Set.of(a, b), activePrerequisites(c));
    }

    @Test
    void replacesThePreviousPrerequisitesAndKeepsTheOnesThatRemain() throws Exception {
        String a = newNode(course);
        String b = newNode(course);
        String c = newNode(course);
        String d = newNode(course);
        mvc.perform(rules(d, "AND", a, b)).andExpect(status().isOk());

        mvc.perform(rules(d, "AND", b, c)).andExpect(status().isOk());

        assertEquals(Set.of(b, c), activePrerequisites(d));
    }

    @Test
    void anEdgeRemovedBeforeCanBeAddedAgain() throws Exception {
        String a = newNode(course);
        String b = newNode(course);
        mvc.perform(rules(b, "AND", a)).andExpect(status().isOk());
        mvc.perform(rules(b, "AND")).andExpect(status().isOk());
        assertEquals(Set.of(), activePrerequisites(b));

        mvc.perform(rules(b, "AND", a)).andExpect(status().isOk());

        assertEquals(Set.of(a), activePrerequisites(b));
    }

    @Test
    void anEdgeAlreadyRemovedKeepsItsRemovalDate() throws Exception {
        String a = newNode(course);
        String b = newNode(course);
        mvc.perform(rules(b, "AND", a)).andExpect(status().isOk());
        mvc.perform(rules(b, "AND")).andExpect(status().isOk());
        Instant removedAt = removalDate(b);
        assertNotNull(removedAt);

        mvc.perform(rules(b, "OR")).andExpect(status().isOk());

        assertEquals(removedAt, removalDate(b));
    }

    @Test
    void anEmptyListLeavesTheNodeWithoutPrerequisites() throws Exception {
        String a = newNode(course);
        String b = newNode(course);
        mvc.perform(rules(b, "AND", a)).andExpect(status().isOk());

        mvc.perform(rules(b, "OR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("OR"))
                .andExpect(jsonPath("$.data.prerequisite_node_ids").isEmpty());

        assertEquals(Set.of(), activePrerequisites(b));
    }

    @Test
    void savingTheSameRuleTwiceLeavesTheSameResult() throws Exception {
        String a = newNode(course);
        String b = newNode(course);
        mvc.perform(rules(b, "AND", a, a)).andExpect(status().isOk());
        mvc.perform(rules(b, "AND", a)).andExpect(status().isOk());

        assertEquals(Set.of(a), activePrerequisites(b));
    }

    @Test
    void rejectsACycleWithConflictAndChangesNothing() throws Exception {
        String a = newNode(course);
        String b = newNode(course);
        String c = newNode(course);
        mvc.perform(rules(a, "AND", b)).andExpect(status().isOk());
        mvc.perform(rules(b, "AND", c)).andExpect(status().isOk());

        mvc.perform(rules(c, "OR", a)).andExpect(status().isConflict());

        assertEquals(Set.of(), activePrerequisites(c));
        assertEquals(PrerequisiteMode.AND, modeOf(c));
    }

    @Test
    void rejectsANodeThatRequiresItself() throws Exception {
        String a = newNode(course);

        mvc.perform(rules(a, "AND", a)).andExpect(status().isConflict());

        assertEquals(Set.of(), activePrerequisites(a));
    }

    @Test
    void rejectsAPrerequisiteThatDoesNotExistWithBadRequest() throws Exception {
        String a = newNode(course);

        mvc.perform(rules(a, "AND", UUID.randomUUID().toString())).andExpect(status().isBadRequest());

        assertEquals(Set.of(), activePrerequisites(a));
    }

    @Test
    void rejectsAPrerequisiteFromAnotherCourseAndKeepsTheCurrentRule() throws Exception {
        String a = newNode(course);
        String b = newNode(course);
        String foreign = newNode(UUID.randomUUID());
        mvc.perform(rules(b, "AND", a)).andExpect(status().isOk());

        mvc.perform(rules(b, "OR", a, foreign)).andExpect(status().isBadRequest());

        assertEquals(Set.of(a), activePrerequisites(b));
        assertEquals(PrerequisiteMode.AND, modeOf(b));
    }

    @Test
    void aStudentCannotChangeTheRules() throws Exception {
        String a = newNode(course);
        String b = newNode(course);

        mvc.perform(rulesAs(Roles.STUDENT, b, "AND", a))
                .andExpect(status().isForbidden());

        assertEquals(Set.of(), activePrerequisites(b));
    }

    @Test
    void anUnknownNodeIsNotFound() throws Exception {
        mvc.perform(rules(UUID.randomUUID().toString(), "AND")).andExpect(status().isNotFound());
    }

    @Test
    void aRecoveryNodeCannotBeAPrerequisite() throws Exception {
        String target = newNode(course);
        String recovery = createNode(section, "RECOVERY");

        mvc.perform(rules(target, "AND", recovery))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_RECOVERY_PREREQUISITE"));

        assertEquals(Set.of(), activePrerequisites(target));
    }

    @Test
    void aRecoveryNodeCannotHaveItsOwnPrerequisites() throws Exception {
        String prerequisite = newNode(course);
        String recovery = createNode(section, "RECOVERY");

        mvc.perform(rules(recovery, "AND", prerequisite))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_RECOVERY_HAS_PREREQUISITES"));
        mvc.perform(post(API + "/nodes/" + recovery + "/prerequisites")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prerequisite_node_id\":\"" + prerequisite + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_RECOVERY_HAS_PREREQUISITES"));
        // Vaciar la regla sigue permitido: no exige nada.
        mvc.perform(rules(recovery, "AND")).andExpect(status().isOk());

        assertEquals(Set.of(), activePrerequisites(recovery));
    }

    @Test
    void aNodeTurnedIntoRecoveryWhileTheRequestWaitsForTheLockGetsNoEdge() throws Exception {
        String prerequisite = newNode(course);
        String owner = newNode(course);
        UUID ownerId = UUID.fromString(owner);
        CountDownLatch locked = new CountDownLatch(1);
        ExecutorService converter = Executors.newSingleThreadExecutor();
        try {
            // Otra transacción toma el lock del roadmap, convierte el nodo en recuperación y tarda
            // en confirmar. Mientras tanto llega la petición: hasta que esa transacción confirme,
            // la base todavía dice que el nodo es estándar.
            Future<?> conversion = converter.submit(() -> OrganizationContext.withOrganization(TestOrganization.ID,
                    () -> transactions.executeWithoutResult(status -> {
                        NodeEntity node = nodes.findById(ownerId).orElseThrow();
                        roadmaps.findByIdForUpdate(node.getSection().getRoadmap().getId());
                        node.setLivesPolicy(LivesPolicy.RECOVERY);
                        nodes.saveAndFlush(node);
                        locked.countDown();
                        pause(CONVERSION_HOLD_MILLIS);
                    })));
            if (!locked.await(LOCK_WAIT_SECONDS, TimeUnit.SECONDS)) {
                // Si la conversión falló antes de tomar el lock, se muestra su causa.
                conversion.get(LOCK_WAIT_SECONDS, TimeUnit.SECONDS);
            }
            assertEquals(0, locked.getCount());

            // Si el dueño se validara antes de tomar el lock, leería «estándar» y la arista quedaría.
            ApiException rejected = assertThrows(ApiException.class,
                    () -> OrganizationContext.withOrganization(TestOrganization.ID,
                            () -> editor.addPrerequisite(ownerId, UUID.fromString(prerequisite))));

            conversion.get(LOCK_WAIT_SECONDS, TimeUnit.SECONDS);
            assertEquals("node.recovery-has-prerequisites", rejected.getMessageKey());
            assertEquals(Set.of(), activePrerequisites(owner));
        } finally {
            converter.shutdownNow();
        }
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    @Test
    void aNodeWithPrerequisitesCannotBecomeARecoveryNode() throws Exception {
        String prerequisite = newNode(course);
        String dependent = newNode(course);
        mvc.perform(rules(dependent, "AND", prerequisite)).andExpect(status().isOk());

        mvc.perform(patch(API + "/nodes/" + dependent).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lives_policy\":\"RECOVERY\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_RECOVERY_NODE_HAS_PREREQUISITES"));

        assertEquals(Set.of(prerequisite), activePrerequisites(dependent));
    }

    @Test
    void aRuleLeftOnlyWithRemovedElementsDoesNotKeepANodeFromBecomingRecovery() throws Exception {
        String prerequisite = newNode(course);
        String dependent = newNode(course);
        mvc.perform(rules(dependent, "AND", prerequisite)).andExpect(status().isOk());
        // El prerrequisito se da de baja: su arista se va, pero la hoja vieja queda en el árbol.
        jdbc.update("UPDATE node SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?", UUID.fromString(prerequisite));
        jdbc.update("UPDATE node_prerequisite SET deleted_at = CURRENT_TIMESTAMP WHERE node_id = ?",
                UUID.fromString(dependent));

        mvc.perform(patch(API + "/nodes/" + dependent).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lives_policy\":\"RECOVERY\"}"))
                .andExpect(status().isOk());

        assertEquals(LivesPolicy.RECOVERY, nodes.findById(UUID.fromString(dependent)).orElseThrow().getLivesPolicy());
        // La hoja vieja no queda guardada: si el prerrequisito volviera, no trabaría a la recuperación.
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM unlock_rule_group "
                + "WHERE owner_id = ? AND deleted_at IS NULL", Integer.class, UUID.fromString(dependent)));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM unlock_rule_operand o "
                + "JOIN unlock_rule_group g ON g.id = o.group_id "
                + "WHERE g.owner_id = ? AND o.deleted_at IS NULL", Integer.class, UUID.fromString(dependent)));
    }

    private MockHttpServletRequestBuilder rules(String nodeId, String mode, String... prerequisiteIds) {
        return rulesAs(Roles.COURSE_PROFESSOR, nodeId, mode, prerequisiteIds);
    }

    private MockHttpServletRequestBuilder rulesAs(String role, String nodeId, String mode,
                                                  String... prerequisiteIds) {
        String ids = prerequisiteIds.length == 0 ? "" : "\"" + String.join("\",\"", prerequisiteIds) + "\"";
        return patch(API + "/nodes/" + nodeId + "/rules").with(actingAs(role, professor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"" + mode + "\",\"prerequisite_node_ids\":[" + ids + "]}");
    }

    private Instant removalDate(String nodeId) {
        return prerequisites.findAllIncludingDeletedByNodeId(UUID.fromString(nodeId)).get(0).getDeletedAt();
    }

    private PrerequisiteMode modeOf(String nodeId) {
        return nodes.findById(UUID.fromString(nodeId)).orElseThrow().getPrerequisiteMode();
    }

    private Set<String> activePrerequisites(String nodeId) {
        return prerequisites.findByNodeId(UUID.fromString(nodeId)).stream()
                .map(NodePrerequisiteEntity::getPrerequisiteNodeId)
                .map(UUID::toString)
                .collect(Collectors.toSet());
    }

    private String newNode(UUID courseId) throws Exception {
        if (section == null || !courseId.equals(course)) {
            String created = create(API + "/courses/" + courseId + "/sections",
                    "{\"name\":\"Unit\",\"sort_order\":1}");
            if (courseId.equals(course)) {
                section = created;
            }
            return createNode(created);
        }
        return createNode(section);
    }

    private String createNode(String sectionId) throws Exception {
        return createNode(sectionId, "STANDARD");
    }

    private String createNode(String sectionId, String livesPolicy) throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":1,\"challenge_id\":\""
                        + UUID.randomUUID() + "\",\"mandatory\":true,\"lives_policy\":\"" + livesPolicy + "\"}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    /** Headers injected by the Gateway. */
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
