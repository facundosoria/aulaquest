package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * P-01 con pedidos simultáneos: dos profesores guardan a la vez reglas que, juntas,
 * cerrarían un ciclo (A exige a B y B exige a A). El bloqueo del roadmap tiene que
 * serializarlos: uno se guarda y el otro se rechaza con 409, nunca los dos.
 */
@SpringBootTest
class PrerequisiteRulesConcurrencyTest {

    private static final String API = "/api/roadmap";

    private static final int ATTEMPTS = 30;

    @Autowired
    private WebApplicationContext context;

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

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
    }

    @Test
    void twoSimultaneousChangesNeverCloseACycleBetweenThem() throws Exception {
        String section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unit\",\"sort_order\":1}");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
                String a = newNode(section);
                String b = newNode(section);
                CyclicBarrier start = new CyclicBarrier(2);
                Future<Integer> first = pool.submit(saveRules(start, a, b));
                Future<Integer> second = pool.submit(saveRules(start, b, a));
                List<Integer> statuses = new ArrayList<>(List.of(first.get(), second.get()));
                statuses.sort(Integer::compare);

                assertEquals(List.of(200, 409), statuses, "intento " + attempt);
                assertFalse(closesCycle(a, b), "intento " + attempt);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private Callable<Integer> saveRules(CyclicBarrier start, String nodeId, String prerequisiteId) {
        return () -> {
            start.await();
            return mvc.perform(patch(API + "/nodes/" + nodeId + "/rules")
                            .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + prerequisiteId + "\"]}"))
                    .andReturn().getResponse().getStatus();
        };
    }

    private boolean closesCycle(String a, String b) {
        return requires(a, b) && requires(b, a);
    }

    private boolean requires(String nodeId, String prerequisiteId) {
        return prerequisites.findByNodeId(UUID.fromString(nodeId)).stream()
                .map(NodePrerequisiteEntity::getPrerequisiteNodeId)
                .anyMatch(id -> id.toString().equals(prerequisiteId));
    }

    private String newNode(String section) throws Exception {
        return create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":1,\"challenge_id\":\""
                        + UUID.randomUUID() + "\",\"lives_policy\":\"STANDARD\",\"mandatory\":true}");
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
