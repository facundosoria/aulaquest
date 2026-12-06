package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.services.PrerequisiteGraphService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P-01: una arista de prerrequisito que cierra un ciclo se rechaza.
 * Cubre el autociclo, el ciclo directo, el de tres nodos, la bifurcación que
 * vuelve a unirse (no es ciclo), las aristas dadas de baja y la lista completa
 * de prerrequisitos de un nodo (la que guarda el PATCH de reglas de HU-13).
 */
@SpringBootTest
class PrerequisiteGraphServiceTest {

    private static final String API = "/api/roadmap";

    private static final String CYCLE_CODE = "error.node.prerequisite-cycle";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private PrerequisiteGraphService graph;

    @Autowired
    private NodePrerequisiteRepository prerequisites;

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
    void acceptsAnEdgeBetweenUnrelatedNodes() throws Exception {
        UUID a = newNode();
        UUID b = newNode();

        assertFalse(graph.closesCycle(a, b));
        assertDoesNotThrow(() -> graph.assertNoCycle(a, List.of(b)));
    }

    @Test
    void rejectsANodeThatRequiresItself() throws Exception {
        UUID a = newNode();

        assertTrue(graph.closesCycle(a, a));
        ApiException error = assertThrows(ApiException.class, () -> graph.assertNoCycle(a, List.of(a)));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertEquals(CYCLE_CODE, error.getDetailMessageCode());
    }

    @Test
    void rejectsADirectCycle() throws Exception {
        UUID a = newNode();
        UUID b = newNode();
        addEdge(a, b);

        assertTrue(graph.closesCycle(b, a));
        assertThrows(ApiException.class, () -> graph.assertNoCycle(b, List.of(a)));
    }

    @Test
    void rejectsACycleOfThreeNodes() throws Exception {
        UUID a = newNode();
        UUID b = newNode();
        UUID c = newNode();
        addEdge(a, b);
        addEdge(b, c);

        assertTrue(graph.closesCycle(c, a));
        assertFalse(graph.closesCycle(a, c));
    }

    @Test
    void acceptsABranchThatJoinsAgain() throws Exception {
        UUID root = newNode();
        UUID left = newNode();
        UUID right = newNode();
        UUID join = newNode();
        addEdge(left, root);
        addEdge(right, root);
        addEdge(join, left);
        addEdge(join, right);

        assertFalse(graph.closesCycle(join, root));
        assertTrue(graph.closesCycle(root, join));
    }

    @Test
    void ignoresLogicallyDeletedEdges() throws Exception {
        UUID a = newNode();
        UUID b = newNode();
        NodePrerequisiteEntity edge = addEdge(a, b);
        edge.softDelete();
        prerequisites.save(edge);

        assertFalse(graph.closesCycle(b, a));
    }

    @Test
    void checksTheWholeListOfPrerequisites() throws Exception {
        UUID a = newNode();
        UUID b = newNode();
        UUID c = newNode();
        addEdge(a, b);

        assertDoesNotThrow(() -> graph.assertNoCycle(b, List.of(c)));
        ApiException error = assertThrows(ApiException.class, () -> graph.assertNoCycle(b, List.of(c, a)));
        assertEquals(CYCLE_CODE, error.getDetailMessageCode());
    }

    @Test
    void replacingTheCurrentEdgesOfANodeIsNotACycle() throws Exception {
        UUID a = newNode();
        UUID b = newNode();
        addEdge(a, b);

        assertDoesNotThrow(() -> graph.assertNoCycle(a, List.of(b)));
    }

    private NodePrerequisiteEntity addEdge(UUID nodeId, UUID prerequisiteNodeId) {
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(nodeId);
        edge.setPrerequisiteNodeId(prerequisiteNodeId);
        return prerequisites.save(edge);
    }

    private UUID newNode() throws Exception {
        if (section == null) {
            section = create(API + "/courses/" + course + "/sections",
                    "{\"name\":\"Unit\",\"sort_order\":1}");
        }
        return UUID.fromString(create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":1,\"challenge_id\":\""
                        + UUID.randomUUID() + "\",\"lives_policy\":\"STANDARD\"}"));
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
