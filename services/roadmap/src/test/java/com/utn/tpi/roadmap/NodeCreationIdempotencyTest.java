package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Idempotency-Key on {@code POST /sections/{sectionId}/nodes} (#413). Real database
 * (Flyway on H2); Motor and ownership are Mockito doubles.
 */
@SpringBootTest
@DisplayName("Idempotent node creation")
class NodeCreationIdempotencyTest {

    /** Private API prefix. */
    private static final String API = "/api/roadmap";

    /** Header under test. */
    private static final String HEADER = "Idempotency-Key";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private NodeRepository nodes;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID challenge = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        RoadmapTestSupport.allowTestOrganization(ownership);
        lenient().when(motorCatalog.fetchPublishedChallenges()).thenReturn(List.of());
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(challenge, "PUBLISHED", NodeType.THEORETICAL_CHALLENGE, professor)));
    }

    @Test
    @DisplayName("a replay returns the original response and creates one node")
    void createNode_should_replayTheOriginalResponse_when_theSameRequestIsRetried() throws Exception {
        String section = createSection("Replay");
        String key = newKey();
        long before = nodes.count();

        String first = perform(createNode(section, body("Replayed")).header(HEADER, key), 201);
        String second = perform(createNode(section, body("Replayed")).header(HEADER, key), 201);

        assertThat(idOf(second)).isEqualTo(idOf(first));
        assertThat(JsonPath.<Object>read(second, "$.data")).isEqualTo(JsonPath.read(first, "$.data"));
        assertThat(nodes.count()).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("the same key with a different body answers 409 and creates nothing")
    void createNode_should_conflict_when_theKeyComesWithADifferentBody() throws Exception {
        String section = createSection("Conflict body");
        String key = newKey();
        perform(createNode(section, body("Original")).header(HEADER, key), 201);
        long before = nodes.count();

        mvc.perform(createNode(section, body("Changed")).header(HEADER, key))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_IDEMPOTENCY_KEY_CONFLICT"));

        assertThat(nodes.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("the same key and body on another section answers 409")
    void createNode_should_conflict_when_theKeyComesWithAnotherSection() throws Exception {
        String key = newKey();
        perform(createNode(createSection("Conflict one"), body("Same")).header(HEADER, key), 201);

        mvc.perform(createNode(createSection("Conflict two"), body("Same")).header(HEADER, key))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_IDEMPOTENCY_KEY_CONFLICT"));
    }

    @Test
    @DisplayName("a malformed key answers 400 and creates nothing")
    void createNode_should_rejectTheKey_when_itIsNotVisibleAscii() throws Exception {
        String section = createSection("Bad key");
        long before = nodes.count();

        for (String key : List.of("short", "has space inside", "x".repeat(129))) {
            mvc.perform(createNode(section, body("Bad key")).header(HEADER, key))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_IDEMPOTENCY_KEY_INVALID"));
        }

        assertThat(nodes.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("concurrent requests with the same key create exactly one node")
    void createNode_should_createOneNode_when_requestsWithTheSameKeyRace() throws Exception {
        String section = createSection("Concurrent");
        String key = newKey();
        String body = body("Raced");
        long before = nodes.count();
        int requests = 4;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        List<Future<MvcResult>> results = new ArrayList<>();
        try {
            for (int i = 0; i < requests; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return mvc.perform(createNode(section, body).header(HEADER, key)).andReturn();
                }));
            }
            start.countDown();
            List<String> ids = new ArrayList<>();
            for (Future<MvcResult> result : results) {
                MvcResult done = result.get(30, TimeUnit.SECONDS);
                assertThat(done.getResponse().getStatus()).isEqualTo(201);
                ids.add(idOf(done.getResponse().getContentAsString()));
            }
            assertThat(ids).hasSize(requests).containsOnly(ids.getFirst());
        } finally {
            pool.shutdownNow();
        }
        assertThat(nodes.count()).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("the same challenge goes into two sections with different keys")
    void createNode_should_allowTheSameChallengeTwice_when_theKeysDiffer() throws Exception {
        String first = perform(createNode(createSection("Reuse one"), body("Reused")).header(HEADER, newKey()), 201);
        String second = perform(createNode(createSection("Reuse two"), body("Reused")).header(HEADER, newKey()), 201);

        assertThat(idOf(second)).isNotEqualTo(idOf(first));
        assertThat(JsonPath.<String>read(second, "$.data.challenge_id")).isEqualTo(challenge.toString());
        assertThat(JsonPath.<String>read(first, "$.data.challenge_id")).isEqualTo(challenge.toString());
    }

    @Test
    @DisplayName("without the header every request creates a node, as before")
    void createNode_should_keepCreating_when_theHeaderIsAbsent() throws Exception {
        String section = createSection("No header");
        long before = nodes.count();

        String first = perform(createNode(section, body("First")), 201);
        String second = perform(createNode(section, body("Second")), 201);

        assertThat(idOf(second)).isNotEqualTo(idOf(first));
        assertThat(nodes.count()).isEqualTo(before + 2);
    }

    @Test
    @DisplayName("a creation that fails a business rule releases the key for a corrected retry")
    void createNode_should_releaseTheKey_when_theCreationFailsOnABusinessRule() throws Exception {
        String section = createSection("Released key");
        perform(createNode(section, body("Taken")), 201);
        String key = newKey();
        long before = nodes.count();

        mvc.perform(createNode(section, body("Taken")).header(HEADER, key))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_DUPLICATE_NAME"));
        assertThat(nodes.count()).isEqualTo(before);

        String retried = perform(createNode(section, body("Fresh")).header(HEADER, key), 201);

        assertThat(idOf(retried)).isNotBlank();
        assertThat(nodes.count()).isEqualTo(before + 1);
    }

    private MockHttpServletRequestBuilder createNode(String section, String body) {
        return post(API + "/sections/" + section + "/nodes").with(asProfessor())
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String perform(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus())
                .as(result.getResponse().getContentAsString()).isEqualTo(expectedStatus);
        return result.getResponse().getContentAsString();
    }

    private String createSection(String name) throws Exception {
        String body = mvc.perform(post(API + "/courses/" + course + "/sections").with(asProfessor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String body(String name) {
        return "{\"type\":\"THEORETICAL_CHALLENGE\",\"name\":\"" + name + "\",\"sort_order\":1,"
                + "\"challenge_id\":\"" + challenge + "\",\"mandatory\":true,\"lives_policy\":\"STANDARD\"}";
    }

    private static String newKey() {
        return "import-" + UUID.randomUUID();
    }

    private static String idOf(String body) {
        return JsonPath.read(body, "$.data.id");
    }

    /** Headers the Gateway injects for the course professor. */
    private RequestPostProcessor asProfessor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
