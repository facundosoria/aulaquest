package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventSource;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentStream;
import ar.edu.utn.frc.tup.p4.assessment.contract.BatchConsentGate;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Client AI events are accepted only under a session consent of version 6 or later. */
class JdbcBatchConsentGateTest {

    private static final UUID SESSION = UUID.randomUUID();
    private static final String HASH = "0".repeat(64);

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final JdbcBatchConsentGate gate = new JdbcBatchConsentGate(jdbc);

    @Test
    void anAiEventIsRejectedUnderConsentV5AndAcceptedUnderV6() {
        AssessmentBatch batch = batch("IDE_AI_SETTINGS_CHANGED");
        when(jdbc.queryForList(anyString(), eq(String.class), eq(SESSION))).thenReturn(List.of("5"));

        assertThatThrownBy(() -> gate.require(SESSION, batch)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("version 6");

        when(jdbc.queryForList(anyString(), eq(String.class), eq(SESSION))).thenReturn(List.of("6"));
        assertThatCode(() -> gate.require(SESSION, batch)).doesNotThrowAnyException();
    }

    @Test
    void aMissingOrUnreadableConsentCountsAsNone() {
        AssessmentBatch batch = batch("AGENT_EDIT_REVERTED");
        when(jdbc.queryForList(anyString(), eq(String.class), eq(SESSION))).thenReturn(List.of("abc"));
        assertThatThrownBy(() -> gate.require(SESSION, batch)).isInstanceOf(IllegalArgumentException.class);

        when(jdbc.queryForList(anyString(), eq(String.class), eq(SESSION))).thenReturn(List.of());
        assertThat(gate.acceptedVersion(SESSION)).isZero();
    }

    @Test
    void aBatchWithoutAiEventsNeverReadsTheConsent() {
        gate.require(SESSION, batch("HEARTBEAT"));

        verifyNoInteractions(jdbc);
        assertThat(BatchConsentGate.requiredVersion(batch("HEARTBEAT"))).isEqualTo(1);
        assertThat(BatchConsentGate.requiredVersion(batch("AGENT_EDIT_PROPOSED"))).isEqualTo(6);
        when(jdbc.queryForList(anyString(), eq(String.class), any(UUID.class))).thenReturn(List.of());
    }

    private static AssessmentBatch batch(String type) {
        ClientEventEnvelope event = new ClientEventEnvelope(UUID.randomUUID(), SESSION, AssessmentStream.CLIENT, 1,
                "2026-11-09T12:00:00.000Z", type, 1, JsonMapper.builder().build().createObjectNode(), HASH, HASH, HASH,
                AssessmentEventSource.AGENT);
        AssessmentBatch batch = mock(AssessmentBatch.class);
        when(batch.events()).thenReturn(List.of(event));
        return batch;
    }
}
