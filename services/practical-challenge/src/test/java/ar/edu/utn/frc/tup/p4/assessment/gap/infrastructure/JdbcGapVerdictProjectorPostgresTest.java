package ar.edu.utn.frc.tup.p4.assessment.gap.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TimelineSummaryDerivation;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** GAP_VERDICT projection (CON-108) into the SERVER stream, over PostgreSQL. */
@Testcontainers(disabledWithoutDocker = true)
class JdbcGapVerdictProjectorPostgresTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(JdbcGapVerdictProjectorPostgresTest.class);

    private static JdbcTemplate jdbcTemplate;

    private final Instant detectedAt = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.MILLIS);
    private final Instant reconciledAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    private JdbcGapVerdictProjector projector;
    private UUID sessionId;
    private AssessmentGap gap;

    @BeforeAll
    static void migratePostgres() {
        DataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @BeforeEach
    void insertSession() {
        projector = new JdbcGapVerdictProjector(jdbcTemplate, new JdbcServerEventAppender(jdbcTemplate));
        sessionId = GapPostgresFixtures.insertSession(jdbcTemplate, null, 9);
        gap = AssessmentGap.sequence(sessionId, new SeqRange(4, 6), detectedAt);
    }

    @AfterEach
    void resetEvidence() {
        jdbcTemplate.execute("TRUNCATE TABLE assessment_events, assessment_batches, assessment_sessions CASCADE");
    }

    @Test
    @DisplayName("an unexplained gap becomes the first SERVER event with the CON-108 payload")
    void projectsTheUnexplainedVerdict() throws Exception {
        projector.projectUnexplained(gap);

        List<Map<String, Object>> events = verdicts();
        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.get("seq")).isEqualTo(1L);
            assertThat(event.get("source")).isEqualTo("INGESTION");
            assertThat(event.get("confidence")).isEqualTo("ATTESTED");
            assertThat(event.get("prev_hash").toString().trim()).isEqualTo(AssessmentEventHasher.genesisHash());
        });
        JsonNode payload = payload(events.get(0));
        assertThat(payload.get("kind").asString()).isEqualTo("SEQ_GAP");
        assertThat(payload.get("from").asLong()).isEqualTo(4L);
        assertThat(payload.get("to").asLong()).isEqualTo(6L);
        assertThat(payload.get("status").asString()).isEqualTo("UNEXPLAINED");
        assertThat(payload.has("refersToEventId")).isFalse();
        assertThat(new TimelineSummaryDerivation(MAPPER).summarize("GAP_VERDICT", events.get(0).get("payload").toString()))
                .isEqualTo("GAP_VERDICT UNEXPLAINED");
    }

    @Test
    @DisplayName("a reconciled gap appends a RECONCILED verdict that refers to the earlier one")
    void projectsTheReconciledVerdictReferringToTheEarlierOne() throws Exception {
        UUID batchId = UUID.randomUUID();
        projector.projectUnexplained(gap);

        projector.projectReconciled(gap, batchId, reconciledAt);

        List<Map<String, Object>> events = verdicts();
        assertThat(events).hasSize(2);
        JsonNode reconciled = payload(events.get(1));
        assertThat(reconciled.get("status").asString()).isEqualTo("RECONCILED");
        assertThat(reconciled.get("kind").asString()).isEqualTo("SEQ_GAP");
        assertThat(reconciled.get("from").asLong()).isEqualTo(4L);
        assertThat(reconciled.get("to").asLong()).isEqualTo(6L);
        assertThat(reconciled.get("reconciledByBatchId").asString()).isEqualTo(batchId.toString());
        assertThat(reconciled.get("refersToEventId").asString()).isEqualTo(events.get(0).get("event_id").toString());
        assertThat(events.get(1).get("seq")).isEqualTo(2L);
        assertThat(events.get(1).get("prev_hash").toString().trim()).isEqualTo(events.get(0).get("event_hash").toString().trim());
        assertThat(payload(events.get(0)).get("status").asString()).isEqualTo("UNEXPLAINED");
    }

    @Test
    @DisplayName("a gap found by the sweep gets its unexplained verdict first, so RECONCILED has something to refer to")
    void appendsTheMissingUnexplainedVerdictBeforeTheReconciledOne() throws Exception {
        projector.projectReconciled(gap, UUID.randomUUID(), reconciledAt);

        List<Map<String, Object>> events = verdicts();
        assertThat(events).hasSize(2);
        assertThat(payload(events.get(0)).get("status").asString()).isEqualTo("UNEXPLAINED");
        assertThat(payload(events.get(1)).get("refersToEventId").asString())
                .isEqualTo(events.get(0).get("event_id").toString());
    }

    @Test
    @DisplayName("projecting the same reconciliation twice appends nothing the second time")
    void projectingTwiceIsIdempotent() {
        UUID batchId = UUID.randomUUID();

        projector.projectUnexplained(gap);
        projector.projectUnexplained(gap);
        projector.projectReconciled(gap, batchId, reconciledAt);
        projector.projectReconciled(gap, batchId, reconciledAt);

        assertThat(verdicts()).hasSize(2);
    }

    private List<Map<String, Object>> verdicts() {
        return jdbcTemplate.queryForList("""
                SELECT event_id, seq, source, confidence, prev_hash, event_hash, payload::text AS payload
                FROM assessment_events
                WHERE session_id = ? AND stream = 'SERVER' AND event_type = 'GAP_VERDICT'
                ORDER BY seq
                """, sessionId);
    }

    private static JsonNode payload(Map<String, Object> event) throws Exception {
        return MAPPER.readTree(event.get("payload").toString());
    }
}
