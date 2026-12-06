package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.application.AttemptRegradeService;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.ChallengeRetestService.BatchView;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestLlmPolicy;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestRubricMode;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventAggregateType;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventBusProperties;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventOutboxEntity;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventOutboxRepository;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventOutboxService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The event that tells a professor a retest batch finished: one per batch, with the organization stored on the batch
 * row, and the bytes the outbox keeps, with the camelCase payload the Notifications service reads.
 */
class RetestFinishedAnnouncerTest {

    private static final Instant NOW = Instant.parse("2026-11-22T12:00:00Z");
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID DOCENTE = UUID.fromString("00000000-0000-4000-8000-0000000000d1");

    private final RetestRepository retests = mock(RetestRepository.class);
    private final PlatformEventOutboxRepository rows = mock(PlatformEventOutboxRepository.class);
    private final PlatformEventBusProperties properties = new PlatformEventBusProperties();
    private RetestFinishedAnnouncer announcer;
    private RetestBatch batch;

    @BeforeEach
    void wire() {
        announcer = new RetestFinishedAnnouncer(retests, new PlatformEventOutboxService(rows, properties),
                properties, Clock.fixed(NOW, ZoneOffset.UTC));
        batch = batchOf("challenge-1", DOCENTE.toString());
    }

    @Test
    void aFinishedBatchQueuesOneEventWithItsOrganizationAndTheCamelCasePayload() throws Exception {
        when(retests.markFinishedNotified(batch.batchId(), NOW)).thenReturn(true);

        assertThat(announcer.announce(batch, summary(true))).isTrue();

        var saved = ArgumentCaptor.forClass(PlatformEventOutboxEntity.class);
        verify(rows).save(saved.capture());
        PlatformEventOutboxEntity row = saved.getValue();
        assertThat(row.getOrganizationId()).isEqualTo(ORGANIZATION);
        assertThat(row.getMessageKey()).isEqualTo("challenge-1");
        assertThat(row.getAggregateType()).isEqualTo(PlatformEventAggregateType.CHALLENGE);
        assertThat(row.getTopic()).isEqualTo("challenges.events");
        var envelope = JsonMapper.builder().build().readTree(row.getEventBody());
        assertThat(envelope.get("event_type").stringValue()).isEqualTo("PRACTICAL_RETEST_FINISHED");
        assertThat(envelope.get("organization_id").stringValue()).isEqualTo(ORGANIZATION.toString());
        var payload = envelope.get("payload");
        assertThat(payload.propertyNames()).containsExactly("challengeId", "batchId", "docenteId", "rising",
                "falling", "unchanged", "failed", "total");
        assertThat(payload.get("challengeId").stringValue()).isEqualTo("challenge-1");
        assertThat(payload.get("batchId").stringValue()).isEqualTo(batch.batchId().toString());
        assertThat(payload.get("docenteId").stringValue()).isEqualTo(DOCENTE.toString());
        assertThat(payload.get("rising").asInt()).isEqualTo(3);
        assertThat(payload.get("falling").asInt()).isEqualTo(2);
        assertThat(payload.get("unchanged").asInt()).isEqualTo(5);
        assertThat(payload.get("failed").asInt()).isEqualTo(1);
        assertThat(payload.get("total").asInt()).isEqualTo(11);
    }

    @Test
    void aBatchThatDidNotFinishQueuesNothingAndIsNotMarked() {
        assertThat(announcer.announce(batch, summary(false))).isFalse();

        verify(retests, never()).markFinishedNotified(any(), any());
        verify(rows, never()).save(any());
    }

    @Test
    void aBatchAnotherInstanceAlreadyAnnouncedQueuesNothing() {
        when(retests.markFinishedNotified(batch.batchId(), NOW)).thenReturn(false);

        assertThat(announcer.announce(batch, summary(true))).isFalse();

        verify(rows, never()).save(any());
    }

    @Test
    void theWorkerAnnouncesEachFinishedBatchOnceAndLeavesTheRunningOnesAlone() {
        ChallengeRetestService service = mock(ChallengeRetestService.class);
        RetestFinishedAnnouncer announced = mock(RetestFinishedAnnouncer.class);
        RetestBatch running = batchOf("challenge-2", "p");
        RetestBatch failing = batchOf("challenge-3", "p");
        when(retests.findBatchesToAnnounce()).thenReturn(List.of(failing, running, batch));
        when(service.viewOf(failing)).thenThrow(new IllegalStateException("boom"));
        when(service.viewOf(running)).thenReturn(new BatchView(running, List.of(), summary(false)));
        when(service.viewOf(batch)).thenReturn(new BatchView(batch, List.of(), summary(true)));
        when(announced.announce(any(), any())).thenReturn(true);
        RetestDispatcher dispatcher = new RetestDispatcher(retests, mock(AttemptRegradeService.class),
                Clock.fixed(NOW, ZoneOffset.UTC), 5, 10, 30);
        dispatcher.setRetestService(service);
        dispatcher.setFinishedAnnouncer(announced);

        dispatcher.runOnce();

        verify(announced).announce(batch, summary(true));
        verify(announced, never()).announce(eq(running), any());
        verify(announced, never()).announce(eq(failing), any());
    }

    @Test
    void withoutTheAnnouncerTheWorkerAnnouncesNothing() {
        RetestDispatcher dispatcher = new RetestDispatcher(retests, mock(AttemptRegradeService.class),
                Clock.fixed(NOW, ZoneOffset.UTC), 5, 10, 30);

        dispatcher.runOnce();

        verify(retests, never()).findBatchesToAnnounce();
    }

    private static RetestBatch batchOf(String challengeId, String requestedBy) {
        return new RetestBatch(UUID.randomUUID(), ORGANIZATION, challengeId, "b".repeat(40), "reason", requestedBy,
                NOW, "key-" + challengeId, "hash", RetestLlmPolicy.REINFER_CHANGED, RetestRubricMode.PINNED, null,
                null);
    }

    private static RetestSummary summary(boolean finished) {
        return new RetestSummary(11, 0, finished ? 0 : 2, 0, 3, 2, 5, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, finished);
    }
}
