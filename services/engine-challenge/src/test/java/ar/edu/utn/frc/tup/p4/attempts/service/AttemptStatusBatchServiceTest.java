package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStatusBatchResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStatusBatchResponse.Found;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStatusBatchResponse.Missing;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ClosureEventPublication;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Batch status lookup used by sibling services: one answer per requested id (duplicates and unknown ids
 * included), and a tri-state closure publication flag (true, false, or null when not applicable or unknown).
 */
class AttemptStatusBatchServiceTest {

    private static final UUID ORG = UUID.randomUUID();

    private final AttemptRepository attempts = mock(AttemptRepository.class);
    private final OutboxEventRepository outbox = mock(OutboxEventRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-03-10T12:00:00Z"), ZoneOffset.UTC);
    private AttemptStatusBatchService service;

    @BeforeEach
    void setUp() {
        service = new AttemptStatusBatchService(attempts, outbox, clock);
    }

    private static AttemptEntity attempt(UUID id, AttemptStatus status) {
        AttemptEntity attempt = new AttemptEntity();
        attempt.setId(id);
        attempt.setStatus(status);
        return attempt;
    }

    private void visible(AttemptEntity... found) {
        when(attempts.findByOrganizationIdAndIdInAndDeletedAtIsNull(any(), any())).thenReturn(List.of(found));
    }

    private void closureEvents(ClosureEventPublication... events) {
        when(outbox.findClosurePublications(anyList(), anyString(), anyList())).thenReturn(List.of(events));
    }

    @Test
    void anUnknownAttemptIsReportedMissingAndSkipsTheOutboxLookup() {
        UUID unknown = UUID.randomUUID();
        visible();

        AttemptStatusBatchResponse response = service.lookup(List.of(unknown), ORG);

        assertThat(response.attempts()).containsExactly(new Missing(unknown, false));
        verifyNoInteractions(outbox);
    }

    @Test
    void everyRequestedIdGetsAnEntryInRequestOrderIncludingDuplicates() {
        UUID known = UUID.randomUUID();
        UUID unknown = UUID.randomUUID();
        visible(attempt(known, AttemptStatus.STARTED));
        closureEvents();

        AttemptStatusBatchResponse response = service.lookup(List.of(unknown, known, known), ORG);

        assertThat(response.attempts()).hasSize(3);
        assertThat(response.attempts().get(0)).isEqualTo(new Missing(unknown, false));
        assertThat(response.attempts().get(1)).isEqualTo(response.attempts().get(2)).isInstanceOf(Found.class);
    }

    @Test
    void theLookupIsScopedToTheCallerOrganization() {
        UUID id = UUID.randomUUID();
        visible();

        service.lookup(List.of(id), ORG);

        verify(attempts).findByOrganizationIdAndIdInAndDeletedAtIsNull(ORG, List.of(id));
    }

    @Test
    void anOpenAttemptIsNotClosedAndHasNoPublicationFlag() {
        UUID id = UUID.randomUUID();
        visible(attempt(id, AttemptStatus.STARTED));
        closureEvents();

        Found found = (Found) service.lookup(List.of(id), ORG).attempts().get(0);

        assertThat(found.found()).isTrue();
        assertThat(found.status()).isEqualTo(AttemptStatus.STARTED);
        assertThat(found.closed()).isFalse();
        assertThat(found.closureEventPublished()).isNull();
        assertThat(found.completedAt()).isNull();
    }

    @Test
    void aCompletedAttemptReportsWhetherItsCompletedEventWasPublished() {
        UUID published = UUID.randomUUID();
        UUID pending = UUID.randomUUID();
        visible(attempt(published, AttemptStatus.COMPLETED), attempt(pending, AttemptStatus.COMPLETED));
        closureEvents(
                new ClosureEventPublication(published, ChallengeEventTypes.CHALLENGE_COMPLETED,
                        OutboxEventStatus.PUBLISHED),
                new ClosureEventPublication(pending, ChallengeEventTypes.CHALLENGE_COMPLETED,
                        OutboxEventStatus.PENDING));

        List<AttemptStatusBatchResponse.Entry> entries = service.lookup(List.of(published, pending), ORG).attempts();

        assertThat(((Found) entries.get(0)).closed()).isTrue();
        assertThat(((Found) entries.get(0)).closureEventPublished()).isTrue();
        assertThat(((Found) entries.get(1)).closureEventPublished()).isFalse();
    }

    @Test
    void aFailedAttemptIsMatchedAgainstTheAbortedEventNotTheCompletedOne() {
        UUID id = UUID.randomUUID();
        visible(attempt(id, AttemptStatus.FAILED));
        closureEvents(
                new ClosureEventPublication(id, ChallengeEventTypes.CHALLENGE_COMPLETED, OutboxEventStatus.PUBLISHED),
                new ClosureEventPublication(id, ChallengeEventTypes.CHALLENGE_ABORTED, OutboxEventStatus.FAILED));

        Found found = (Found) service.lookup(List.of(id), ORG).attempts().get(0);

        assertThat(found.closed()).isTrue();
        assertThat(found.closureEventPublished()).isFalse();
    }

    @Test
    void aClosedAttemptWithoutAnyClosureEventHasAnUnknownPublicationState() {
        UUID id = UUID.randomUUID();
        visible(attempt(id, AttemptStatus.COMPLETED));
        closureEvents();

        Found found = (Found) service.lookup(List.of(id), ORG).attempts().get(0);

        assertThat(found.closed()).isTrue();
        assertThat(found.closureEventPublished()).isNull();
    }

    @Test
    void completionTimeIsConvertedFromLocalTimeUsingTheClockZone() {
        UUID id = UUID.randomUUID();
        AttemptEntity completed = attempt(id, AttemptStatus.COMPLETED);
        completed.setCompletedAt(LocalDateTime.of(2026, 3, 9, 18, 30));
        completed.setClosureReason("PASSED");
        visible(completed);
        closureEvents();

        Found found = (Found) service.lookup(List.of(id), ORG).attempts().get(0);

        assertThat(found.completedAt()).isEqualTo(Instant.parse("2026-03-09T18:30:00Z"));
        assertThat(found.closureReason()).isEqualTo("PASSED");
    }

    @Test
    void theOutboxIsQueriedOnlyForVisibleAttemptsAndForBothClosureEventTypes() {
        UUID visibleId = UUID.randomUUID();
        UUID hiddenId = UUID.randomUUID();
        visible(attempt(visibleId, AttemptStatus.COMPLETED));
        closureEvents();

        service.lookup(List.of(visibleId, hiddenId), ORG);

        verify(outbox).findClosurePublications(List.of(visibleId), AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT,
                List.of(ChallengeEventTypes.CHALLENGE_COMPLETED, ChallengeEventTypes.CHALLENGE_ABORTED));
    }
}
