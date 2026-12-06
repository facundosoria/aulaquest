package ar.edu.utn.frc.tup.p4.assessment.store;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;

class JdbcServerEventAppenderTest {

    private static final UUID SESSION = UUID.fromString("d9428888-122b-4a3b-8b5a-55b1e3f6a102");
    private static final Instant AT = Instant.parse("2026-10-07T12:00:00.123456Z");

    private JdbcTemplate jdbc;
    private JdbcServerEventAppender appender;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        appender = new JdbcServerEventAppender(jdbc);
    }

    @Test
    void locksTheSessionRowAndTellsWhetherItExists() {
        when(jdbc.queryForList(contains("FOR UPDATE"), eq(String.class), any(UUID.class)))
                .thenReturn(List.of(SESSION.toString()), List.of());

        assertThat(appender.lockSession(SESSION)).isTrue();
        assertThat(appender.lockSession(SESSION)).isFalse();
    }

    @Test
    void theFirstEventOfAStreamStartsAtOneChainedToGenesis() {
        when(jdbc.queryForObject(contains("MAX(seq)"), eq(Long.class), any(UUID.class))).thenReturn(1L);
        when(jdbc.queryForList(contains("ORDER BY seq DESC"), eq(String.class), any(UUID.class)))
                .thenReturn(List.of());
        ObjectNode payload = JsonNodeFactory.instance.objectNode().put("reason", "LOGOUT");

        appender.append(SESSION, "SESSION_REVOKED", "SESSION_API", payload, AT);

        Object[] row = insertedRow();
        Instant millis = Instant.parse("2026-10-07T12:00:00.123Z");
        String payloadHash = AssessmentEventHasher.payloadHash(payload);
        assertThat(row[1]).isEqualTo(SESSION);
        assertThat(row[2]).isEqualTo("SERVER");
        assertThat(row[3]).isEqualTo(1L);
        assertThat(row[4]).isEqualTo(Timestamp.from(millis));
        assertThat(row[6]).isEqualTo("SESSION_REVOKED");
        assertThat(row[8]).isEqualTo("{\"reason\":\"LOGOUT\"}");
        assertThat(row[10]).isEqualTo(payloadHash);
        assertThat(row[11]).isEqualTo(AssessmentEventHasher.genesisHash());
        assertThat(row[12]).isEqualTo(JdbcServerEventAppender.eventHash(SESSION, 1L, millis, "SESSION_REVOKED",
                payloadHash, AssessmentEventHasher.genesisHash(), "SESSION_API"));
        assertThat(row[13]).isEqualTo("SESSION_API");
    }

    @Test
    void aLaterEventChainsToTheLastHashOfTheStream() {
        when(jdbc.queryForObject(contains("MAX(seq)"), eq(Long.class), any(UUID.class))).thenReturn(4L);
        when(jdbc.queryForList(contains("ORDER BY seq DESC"), eq(String.class), any(UUID.class)))
                .thenReturn(List.of("a".repeat(64) + " "));

        appender.append(SESSION, "SESSION_STARTED", "SESSION_API", JsonNodeFactory.instance.objectNode(), AT);

        Object[] row = insertedRow();
        assertThat(row[3]).isEqualTo(4L);
        assertThat(row[11]).isEqualTo("a".repeat(64));
    }

    @Test
    void theEventHashCoversTypeSourceAndChain() {
        Instant millis = Instant.parse("2026-10-07T12:00:00.123Z");
        String base = JdbcServerEventAppender.eventHash(SESSION, 2L, millis, "A", "p", "q", "SESSION_API");

        assertThat(base).matches("[0-9a-f]{64}");
        assertThat(JdbcServerEventAppender.eventHash(SESSION, 2L, millis, "B", "p", "q", "SESSION_API"))
                .isNotEqualTo(base);
        assertThat(JdbcServerEventAppender.eventHash(SESSION, 2L, millis, "A", "p", "r", "SESSION_API"))
                .isNotEqualTo(base);
        assertThat(JdbcServerEventAppender.eventHash(SESSION, 2L, millis, "A", "p", "q", "INGESTION"))
                .isNotEqualTo(base);
    }

    @Test
    void countsTheEventsOfOneType() {
        when(jdbc.queryForObject(contains("COUNT(*)"), eq(Long.class), any(UUID.class), eq("BATCH_REJECTED")))
                .thenReturn(3L);

        assertThat(appender.countOfType(SESSION, "BATCH_REJECTED")).isEqualTo(3L);
    }

    private Object[] insertedRow() {
        Object[] arguments = mockingDetails(jdbc).getInvocations().stream()
                .filter(invocation -> "update".equals(invocation.getMethod().getName()))
                .map(invocation -> invocation.getArguments())
                .filter(args -> String.valueOf(args[0]).contains("INSERT INTO assessment_events"))
                .findFirst().orElseThrow();
        return java.util.Arrays.copyOfRange(arguments, 1, arguments.length);
    }
}
