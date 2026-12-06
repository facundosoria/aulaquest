package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Issue #180 - {@code Idempotency-Key} on {@code POST /items} and {@code POST /contents}, against PostgreSQL.
 *
 * <p><strong>Needs Docker.</strong> The concurrency guarantee depends on PostgreSQL blocking the second insert of
 * the same primary key until the first transaction ends; without Docker JUnit skips this class.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class IdempotencyKeyPostgresTest {

    private static final String ITEMS = "/api/theoretical-challenge/items";
    private static final String CONTENTS = "/api/theoretical-challenge/contents";
    private static final String HEADER = "Idempotency-Key";
    private static final String TEACHER = "3f0c1a80-0180-4180-8180-000000000180";
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000180");
    private static final String REUSED = "THEORY_IDEMPOTENCY_KEY_REUSED";

    /** How many requests with the same key are sent at once. */
    private static final int CONCURRENT = 4;
    private static final long TIMEOUT_SECONDS = 30;

    private static final String QUESTION = """
            {"statement": "%s", "type": "MULTIPLE_CHOICE",
             "payload": {"options": ["FIFO", "LIFO"]}, "criterion": {"correct_index": 1}}""";

    /** HU111: course membership is covered by CourseBankIntegrationTest. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ObjectMapper mapper;

    private MockMvc mockMvc;

    @DynamicPropertySource
    static void postgres(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MigratedPostgres::url);
        registry.add("spring.datasource.username", () -> MigratedPostgres.APP_USER);
        registry.add("spring.datasource.password", () -> MigratedPostgres.APP_PASSWORD);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> MigratedPostgres.SCHEMA);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "false");
        // One connection per concurrent request plus room for the replay reads.
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> String.valueOf(CONCURRENT * 2));
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterEach
    void cleanUp() throws SQLException {
        // The app user cannot delete (HU20): the owner cleans up.
        try (Connection owner = MigratedPostgres.asOwner(); Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.request_idempotency WHERE principal_id = '" + TEACHER + "'");
            statement.execute("DELETE FROM teoricos.content_items WHERE content_id IN "
                    + "(SELECT id FROM teoricos.contents WHERE author_id = '" + TEACHER + "')");
            statement.execute("DELETE FROM teoricos.contents WHERE author_id = '" + TEACHER + "'");
            statement.execute("DELETE FROM teoricos.challenge_owner WHERE author_id = '" + TEACHER + "'");
            statement.execute("DELETE FROM teoricos.item_audit WHERE author_id = '" + TEACHER + "'");
            for (final String items : new String[] {"source_item_id IS NOT NULL", "source_item_id IS NULL"}) {
                statement.execute("DELETE FROM teoricos.item_versions WHERE item_id IN "
                        + "(SELECT id FROM teoricos.items WHERE author_id = '" + TEACHER + "' AND " + items + ")");
                statement.execute("DELETE FROM teoricos.items WHERE author_id = '" + TEACHER + "' AND " + items);
            }
        }
    }

    // ---------------------------------------------------------------- POST /items

    @Test
    @DisplayName("Issue #180 - POST /items: an identical retry replays the original 201 and creates nothing")
    void itemReplayReturnsTheOriginalResponse() throws Exception {
        final String key = "imp-" + UUID.randomUUID() + "-q1";
        final MockHttpServletResponse first = createItem(key, "Que politica sigue una pila?");
        final MockHttpServletResponse second = createItem(key, "Que politica sigue una pila?");

        assertThat(first.getStatus()).isEqualTo(201);
        assertThat(second.getStatus()).isEqualTo(201);
        assertThat(json(second)).isEqualTo(json(first));
        assertThat(count("SELECT count(*) FROM teoricos.items WHERE author_id = ?")).isEqualTo(1);
    }

    @Test
    @DisplayName("Issue #180 - POST /items: the same key with a different body answers 409 with a stable code")
    void itemConflictingRetryIsRejected() throws Exception {
        final String key = "imp-" + UUID.randomUUID() + "-q1";
        assertThat(createItem(key, "Version 1").getStatus()).isEqualTo(201);

        final MockHttpServletResponse conflict = createItem(key, "Version 2");

        assertThat(conflict.getStatus()).isEqualTo(409);
        assertThat(json(conflict).get("code").asString()).isEqualTo(REUSED);
        assertThat(count("SELECT count(*) FROM teoricos.items WHERE author_id = ?")).isEqualTo(1);
    }

    @Test
    @DisplayName("Issue #180 - POST /items: concurrent requests with the same key create one item")
    void itemConcurrentRequestsCreateOneItem() throws Exception {
        final String key = "imp-" + UUID.randomUUID() + "-q1";
        final List<MockHttpServletResponse> responses = concurrently(() -> createItem(key, "Concurrente"));

        assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsOnly(201);
        assertThat(responses).extracting(response -> json(response).get("item_id").asLong())
                .containsOnly(json(responses.getFirst()).get("item_id").asLong());
        assertThat(count("SELECT count(*) FROM teoricos.items WHERE author_id = ?")).isEqualTo(1);
    }

    @Test
    @DisplayName("Issue #180 - POST /items: keyed requests racing on the same HU84 origin create one item, no error")
    void keyedRequestsRacingOnTheSameOriginCreateOneItem() throws Exception {
        final UUID generation = UUID.randomUUID();
        final AtomicInteger next = new AtomicInteger();
        final List<MockHttpServletResponse> responses = concurrently(() -> createItem(
                "imp-" + UUID.randomUUID() + "-q" + next.incrementAndGet(), "Con origen", generation));

        assertThat(responses).extracting(MockHttpServletResponse::getStatus).allMatch(status -> status / 100 == 2);
        assertThat(responses).extracting(response -> json(response).get("item_id").asLong())
                .containsOnly(json(responses.getFirst()).get("item_id").asLong());
        assertThat(count("SELECT count(*) FROM teoricos.items WHERE author_id = ?")).isEqualTo(1);
    }

    @Test
    @DisplayName("Issue #180 - POST /items without the header keeps creating one item per call")
    void itemWithoutHeaderKeepsTodaysBehavior() throws Exception {
        assertThat(createItem(null, "Cargada a mano").getStatus()).isEqualTo(201);
        assertThat(createItem(null, "Cargada a mano").getStatus()).isEqualTo(201);

        assertThat(count("SELECT count(*) FROM teoricos.items WHERE author_id = ?")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM teoricos.request_idempotency WHERE principal_id = ?")).isZero();
    }

    @Test
    @DisplayName("Issue #180 - an Idempotency-Key that is not 8 to 128 visible ASCII characters answers 400")
    void invalidKeyIsRejected() throws Exception {
        assertThat(createItem("short", "Clave corta").getStatus()).isEqualTo(400);
        assertThat(createItem("has spaces inside", "Clave con espacios").getStatus()).isEqualTo(400);
        assertThat(count("SELECT count(*) FROM teoricos.items WHERE author_id = ?")).isZero();
    }

    // ---------------------------------------------------------------- POST /contents

    @Test
    @DisplayName("Issue #180 - POST /contents: an identical retry replays the original 201 and creates nothing")
    void contentReplayReturnsTheOriginalResponse() throws Exception {
        final String body = compositionOf(UUID.randomUUID(), versionOf("Pregunta del contenido"));
        final String key = "imp-" + UUID.randomUUID() + "-ch1-c";

        final MockHttpServletResponse first = compose(key, body);
        final MockHttpServletResponse second = compose(key, body);

        assertThat(first.getStatus()).isEqualTo(201);
        assertThat(second.getStatus()).isEqualTo(201);
        assertThat(json(second)).isEqualTo(json(first));
        assertThat(second.getHeader("Location")).isEqualTo(first.getHeader("Location"));
        assertThat(count("SELECT count(*) FROM teoricos.contents WHERE author_id = ?")).isEqualTo(1);
    }

    @Test
    @DisplayName("Issue #180 - POST /contents: the same key with a different body answers 409 with a stable code")
    void contentConflictingRetryIsRejected() throws Exception {
        final long version = versionOf("Pregunta del contenido");
        final String key = "imp-" + UUID.randomUUID() + "-ch1-c";
        assertThat(compose(key, compositionOf(UUID.randomUUID(), version)).getStatus()).isEqualTo(201);

        final MockHttpServletResponse conflict = compose(key, compositionOf(UUID.randomUUID(), version));

        assertThat(conflict.getStatus()).isEqualTo(409);
        assertThat(json(conflict).get("code").asString()).isEqualTo(REUSED);
        assertThat(count("SELECT count(*) FROM teoricos.contents WHERE author_id = ?")).isEqualTo(1);
    }

    @Test
    @DisplayName("Issue #180 - POST /contents: concurrent requests with the same key create one content")
    void contentConcurrentRequestsCreateOneContent() throws Exception {
        final String body = compositionOf(UUID.randomUUID(), versionOf("Pregunta concurrente"));
        final String key = "imp-" + UUID.randomUUID() + "-ch1-c";

        final List<MockHttpServletResponse> responses = concurrently(() -> compose(key, body));

        assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsOnly(201);
        assertThat(responses).extracting(response -> json(response).get("content_id").asString())
                .containsOnly(json(responses.getFirst()).get("content_id").asString());
        assertThat(count("SELECT count(*) FROM teoricos.contents WHERE author_id = ?")).isEqualTo(1);
    }

    @Test
    @DisplayName("Issue #180 - POST /contents without the header keeps today's behavior")
    void contentWithoutHeaderKeepsTodaysBehavior() throws Exception {
        final MockHttpServletResponse composed = compose(null,
                compositionOf(UUID.randomUUID(), versionOf("Sin clave")));

        assertThat(composed.getStatus()).isEqualTo(201);
        assertThat(composed.getHeader("Location")).endsWith("/teacher-view");
        assertThat(count("SELECT count(*) FROM teoricos.request_idempotency WHERE principal_id = ?")).isZero();
    }

    @Test
    @DisplayName("Issue #180 - the key is scoped per endpoint: the same key on items and contents does not collide")
    void theKeyIsScopedPerEndpoint() throws Exception {
        final String key = "imp-" + UUID.randomUUID() + "-shared";
        assertThat(createItem(key, "Pregunta con clave").getStatus()).isEqualTo(201);

        final MockHttpServletResponse composed = compose(key,
                compositionOf(UUID.randomUUID(), versionOf("Otra pregunta")));

        assertThat(composed.getStatus()).isEqualTo(201);
    }

    // ---------------------------------------------------------------- helpers

    private MockHttpServletResponse createItem(final String key, final String statement) throws Exception {
        return mockMvc.perform(withKey(asTeacher(post(ITEMS).param("cohortId", COURSE.toString())), key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(QUESTION.formatted(statement))).andReturn().getResponse();
    }

    private MockHttpServletResponse createItem(final String key, final String statement, final UUID generation)
            throws Exception {
        final String question = QUESTION.formatted(statement);
        final String withOrigin = question.substring(0, question.lastIndexOf('}'))
                + ", \"origin\": {\"generation_request_id\": \"" + generation + "\", \"position\": 1}}";
        return mockMvc.perform(withKey(asTeacher(post(ITEMS).param("cohortId", COURSE.toString())), key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(withOrigin)).andReturn().getResponse();
    }

    private MockHttpServletResponse compose(final String key, final String body) throws Exception {
        return mockMvc.perform(withKey(asTeacher(post(CONTENTS)), key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)).andReturn().getResponse();
    }

    private long versionOf(final String statement) throws Exception {
        final MockHttpServletResponse created = createItem(null, statement);
        assertThat(created.getStatus()).isEqualTo(201);
        return json(created).get("item_version_id").asLong();
    }

    private static String compositionOf(final UUID challenge, final long version) {
        return "{\"challenge_id\": \"%s\", \"items\": [{\"item_version_id\": %d, \"order\": 1, \"points\": 100}]}"
                .formatted(challenge, version);
    }

    private static MockHttpServletRequestBuilder withKey(final MockHttpServletRequestBuilder builder,
                                                         final String key) {
        return key == null ? builder : builder.header(HEADER, key);
    }

    private static MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder builder) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    private JsonNode json(final MockHttpServletResponse response) {
        try {
            return mapper.readTree(response.getContentAsString());
        } catch (java.io.UnsupportedEncodingException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static List<MockHttpServletResponse> concurrently(final Callable<MockHttpServletResponse> request)
            throws Exception {
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT);
        try {
            final List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (int i = 0; i < CONCURRENT; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return request.call();
                }));
            }
            start.countDown();
            final List<MockHttpServletResponse> responses = new ArrayList<>();
            for (final Future<MockHttpServletResponse> future : futures) {
                responses.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            return responses;
        } finally {
            pool.shutdownNow();
        }
    }

    private static long count(final String sql) throws SQLException {
        try (Connection owner = MigratedPostgres.asOwner(); PreparedStatement query = owner.prepareStatement(sql)) {
            query.setString(1, TEACHER);
            try (ResultSet result = query.executeQuery()) {
                result.next();
                return result.getLong(1);
            }
        }
    }
}
