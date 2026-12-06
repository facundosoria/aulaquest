package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLWarning;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V40 against real Flyway and PostgreSQL: the database is migrated to V37, outbox rows in every state and in both
 * wire formats are inserted, and then V40 runs on top of them. A converted body is compared as JSON (the rewrite
 * goes through jsonb, so it is semantically equal but not byte-for-byte equal); the rows the migration does not
 * convert are compared as exact text.
 */
@Testcontainers(disabledWithoutDocker = true)
class LlmOutboxSnakeCaseMigrationPostgresTest {

    private static final String ATTEMPT = "8be1f600-32c8-4526-8a9f-8f16982bc33c";
    private static final String COHORT = "0d4680bb-8249-4c33-b468-307b55bd0031";
    private static final String LEARNER = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String TRICKY_TEXT = "my attemptId, eventId and interactionId are just words";
    private static final String ENVELOPE_TAIL = "\"timestamp\":\"2026-10-11T12:34:56Z\","
            + "\"producer\":\"tema-05-practice-service\"";

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(LlmOutboxSnakeCaseMigrationPostgresTest.class);

    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void startFromAnEmptyDatabase() {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .cleanDisabled(false).load().clean();
    }

    @Test
    void renamesOnlyTheKeysOfRowsStillWaitingAndLeavesTheOtherRowsExactlyAsTheyWere() throws Exception {
        flyway("37").migrate();
        UUID legacySnapshot = insert("PENDING", camelSnapshot());
        UUID legacyHeld = insert("HELD", camelLegacy());
        UUID published = insert("PUBLISHED", camelLegacy());
        UUID failed = insert("FAILED", camelLegacy());
        UUID alreadySnake = insert("PENDING", snakeLegacy());
        UUID notJson = insert("PENDING", "this is not json");
        String publishedBefore = body(published);
        String failedBefore = body(failed);
        String snakeBefore = body(alreadySnake);

        flyway("108").migrate();

        JsonNode snapshot = mapper.readTree(body(legacySnapshot));
        assertThat(snapshot).isEqualTo(mapper.readTree(snakeSnapshot()));
        assertThat(fieldNames(snapshot)).containsExactlyInAnyOrder(
                "event_id", "event_type", "event_version", "timestamp", "producer", "payload");
        assertThat(snapshot.at("/payload/transcript/0/content").asText()).isEqualTo(TRICKY_TEXT);
        assertThat(mapper.readTree(body(legacyHeld))).isEqualTo(mapper.readTree(snakeLegacy()));
        assertThat(body(published)).isEqualTo(publishedBefore);
        assertThat(body(failed)).isEqualTo(failedBefore);
        assertThat(body(alreadySnake)).isEqualTo(snakeBefore);
        assertThat(body(notJson)).isEqualTo("this is not json");
    }

    @Test
    void whenTheMigrationIsAlreadyAppliedARerunConvertsOnlyTheRowQueuedAfterwardsAndIsANoOpOnTheRest()
            throws Exception {
        flyway("108").migrate();
        UUID snake = insert("HELD", snakeSnapshot());
        UUID published = insert("PUBLISHED", camelLegacy());
        UUID notJson = insert("PENDING", "still not json");
        String snakeBefore = body(snake);
        String publishedBefore = body(published);
        UUID queuedAfterwards = insert("PENDING", camelSnapshot());

        List<String> warnings = runMigrationScript();
        String afterFirstRun = body(queuedAfterwards);
        runMigrationScript();

        assertThat(mapper.readTree(afterFirstRun)).isEqualTo(mapper.readTree(snakeSnapshot()));
        assertThat(body(queuedAfterwards)).isEqualTo(afterFirstRun);
        assertThat(body(snake)).isEqualTo(snakeBefore);
        assertThat(body(published)).isEqualTo(publishedBefore);
        assertThat(body(notJson)).isEqualTo("still not json");
        assertThat(warnings).anyMatch(warning -> warning.contains(notJson.toString()));
    }

    @Test
    void whenBothSpellingsArePresentTheSnakeCaseValueWinsAndTheCamelCaseKeyIsDropped() throws Exception {
        flyway("108").migrate();
        UUID both = insert("PENDING", "{\"eventId\":\"old-id\",\"event_id\":\"new-id\",\"eventType\":\"ATTEMPT_CLOSED\","
                + ENVELOPE_TAIL + ",\"event_version\":1,\"payload\":{\"attemptId\":\"old-attempt\","
                + "\"attempt_id\":\"" + ATTEMPT + "\",\"transcript\":[]}}");

        runMigrationScript();

        JsonNode converted = mapper.readTree(body(both));
        assertThat(fieldNames(converted)).containsExactlyInAnyOrder(
                "event_id", "event_type", "event_version", "timestamp", "producer", "payload");
        assertThat(converted.get("event_id").asText()).isEqualTo("new-id");
        assertThat(fieldNames(converted.get("payload"))).containsExactlyInAnyOrder("attempt_id", "transcript");
        assertThat(converted.at("/payload/attempt_id").asText()).isEqualTo(ATTEMPT);
    }

    @Test
    void aDuplicatedKeyKeepsItsLastValueBecauseJsonbReserializesTheBody() throws Exception {
        flyway("108").migrate();
        UUID duplicate = insert("HELD", "{\"eventId\":\"first\",\"eventId\":\"last\",\"eventType\":\"ATTEMPT_CLOSED\","
                + "\"eventVersion\":1," + ENVELOPE_TAIL + ",\"payload\":{\"attemptId\":\"" + ATTEMPT
                + "\",\"transcript\":[]}}");

        runMigrationScript();

        JsonNode converted = mapper.readTree(body(duplicate));
        assertThat(converted.get("event_id").asText()).isEqualTo("last");
        assertThat(converted.has("eventId")).isFalse();
    }

    @Test
    void anEmptyTranscriptStaysAnEmptyArray() throws Exception {
        flyway("108").migrate();
        UUID empty = insert("PENDING", "{\"eventId\":\"id\",\"eventType\":\"ATTEMPT_CLOSED\",\"eventVersion\":1,"
                + ENVELOPE_TAIL + ",\"payload\":{\"attemptId\":\"" + ATTEMPT + "\",\"transcript\":[]}}");

        runMigrationScript();

        JsonNode converted = mapper.readTree(body(empty));
        assertThat(converted.at("/payload/attempt_id").asText()).isEqualTo(ATTEMPT);
        assertThat(converted.at("/payload/transcript").isArray()).isTrue();
        assertThat(converted.at("/payload/transcript")).isEmpty();
    }

    @Test
    void aTranscriptTurnThatIsNotAnObjectIsKeptAsItIsAndDoesNotAbortTheRewriteOfTheOthers() throws Exception {
        flyway("108").migrate();
        UUID odd = insert("PENDING", "{\"eventId\":\"id\",\"eventType\":\"ATTEMPT_CLOSED\",\"eventVersion\":1,"
                + ENVELOPE_TAIL + ",\"payload\":{\"attemptId\":\"" + ATTEMPT + "\",\"transcript\":[\"plain text\","
                + "7,null,{\"interactionId\":\"turn-1\",\"role\":\"student\",\"content\":\"Question\"}]}}");

        runMigrationScript();

        JsonNode transcript = mapper.readTree(body(odd)).at("/payload/transcript");
        assertThat(transcript.size()).isEqualTo(4);
        assertThat(transcript.get(0).asText()).isEqualTo("plain text");
        assertThat(transcript.get(1).asInt()).isEqualTo(7);
        assertThat(transcript.get(2).isNull()).isTrue();
        assertThat(transcript.get(3).get("interaction_id").asText()).isEqualTo("turn-1");
        assertThat(transcript.get(3).has("interactionId")).isFalse();
    }

    @Test
    void aBodyThatJsonbCannotRepresentStaysUnchangedAndOnlyWarnsInsteadOfAbortingTheMigration() throws Exception {
        flyway("108").migrate();
        String withNulCharacter = "{\"eventId\":\"id\",\"eventType\":\"ATTEMPT_CLOSED\",\"eventVersion\":1,"
                + ENVELOPE_TAIL + ",\"payload\":{\"attemptId\":\"" + ATTEMPT
                + "\",\"transcript\":[{\"role\":\"student\",\"content\":\"nul \\u0000 here\"}]}}";
        UUID unrepresentable = insert("HELD", withNulCharacter);
        UUID convertible = insert("PENDING", camelLegacy());

        List<String> warnings = runMigrationScript();

        assertThat(body(unrepresentable)).isEqualTo(withNulCharacter);
        assertThat(warnings).anyMatch(warning -> warning.contains(unrepresentable.toString()));
        assertThat(mapper.readTree(body(convertible))).isEqualTo(mapper.readTree(snakeLegacy()));
    }

    /** Rows without an organization cannot cross V109, so the historical rewrite stops before it. */
    private Flyway flyway(String target) {
        var configuration = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        if (target != null) {
            configuration.target(target);
        }
        return configuration.load();
    }

    /** Runs the script again, the way an operator would, and returns the warnings it raised. */
    private List<String> runMigrationScript() throws Exception {
        String script = new String(new ClassPathResource("db/migration/V40__llm_outbox_snake_case_wire.sql")
                .getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        List<String> warnings = new ArrayList<>();
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.execute(script);
            for (SQLWarning warning = statement.getWarnings(); warning != null; warning = warning.getNextWarning()) {
                warnings.add(warning.getMessage());
            }
        }
        return warnings;
    }

    private UUID insert(String status, String eventBody) throws Exception {
        UUID id = UUID.randomUUID();
        try (Connection connection = connection(); PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO llm_event_outbox (event_id, aggregate_id, event_type, event_body, traceparent, "
                        + "request_id, status, attempts, created_at) "
                        + "VALUES (?, ?, 'ATTEMPT_CLOSED', ?, ?, 'request', ?, 0, now())")) {
            statement.setObject(1, id);
            statement.setString(2, UUID.randomUUID().toString());
            statement.setString(3, eventBody);
            statement.setString(4, "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
            statement.setString(5, status);
            statement.executeUpdate();
        }
        return id;
    }

    private String body(UUID id) throws Exception {
        try (Connection connection = connection(); PreparedStatement statement = connection
                .prepareStatement("SELECT event_body FROM llm_event_outbox WHERE event_id = ?")) {
            statement.setObject(1, id);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getString(1);
            }
        }
    }

    private Connection connection() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static String camelLegacy() {
        return """
                {"eventId":"ca6c5ba2-a0ee-4ec0-aa40-a188d61cd581","eventType":"ATTEMPT_CLOSED","eventVersion":1,
                 "timestamp":"2026-10-11T12:34:56Z","producer":"tema-05-practice-service",
                 "payload":{"attemptId":"%s","courseCohortId":"%s","learnerId":"%s",
                   "transcript":[{"role":"student","content":"%s"},{"role":"tutor","content":"Read the test."}]}}
                """.formatted(ATTEMPT, COHORT, LEARNER, TRICKY_TEXT);
    }

    private static String snakeLegacy() {
        return """
                {"event_id":"ca6c5ba2-a0ee-4ec0-aa40-a188d61cd581","event_type":"ATTEMPT_CLOSED","event_version":1,
                 "timestamp":"2026-10-11T12:34:56Z","producer":"tema-05-practice-service",
                 "payload":{"attempt_id":"%s","course_cohort_id":"%s","learner_id":"%s",
                   "transcript":[{"role":"student","content":"%s"},{"role":"tutor","content":"Read the test."}]}}
                """.formatted(ATTEMPT, COHORT, LEARNER, TRICKY_TEXT);
    }

    private static String camelSnapshot() {
        return """
                {"eventId":"ca6c5ba2-a0ee-4ec0-aa40-a188d61cd581","eventType":"ATTEMPT_CLOSED","eventVersion":1,
                 "timestamp":"2026-10-11T12:34:56Z","producer":"tema-05-practice-service",
                 "payload":{"attemptId":"%s","challengeId":"challenge-1","courseCohortId":"%s","learnerId":"%s",
                   "conversationId":null,
                   "transcript":[{"interactionId":"7a3e813f-b88c-4cf2-9e8a-0d8591ef528c","position":0,
                     "role":"student","content":"%s","at":"2026-10-11T12:30:00Z","outcome":"completed"}]}}
                """.formatted(ATTEMPT, COHORT, LEARNER, TRICKY_TEXT);
    }

    private static String snakeSnapshot() {
        return """
                {"event_id":"ca6c5ba2-a0ee-4ec0-aa40-a188d61cd581","event_type":"ATTEMPT_CLOSED","event_version":1,
                 "timestamp":"2026-10-11T12:34:56Z","producer":"tema-05-practice-service",
                 "payload":{"attempt_id":"%s","challenge_id":"challenge-1","course_cohort_id":"%s","learner_id":"%s",
                   "conversation_id":null,
                   "transcript":[{"interaction_id":"7a3e813f-b88c-4cf2-9e8a-0d8591ef528c","position":0,
                     "role":"student","content":"%s","at":"2026-10-11T12:30:00Z","outcome":"completed"}]}}
                """.formatted(ATTEMPT, COHORT, LEARNER, TRICKY_TEXT);
    }
}
