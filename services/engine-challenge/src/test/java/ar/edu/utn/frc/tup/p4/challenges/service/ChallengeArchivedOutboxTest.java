package ar.edu.utn.frc.tup.p4.challenges.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeArchivedPayload;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Unit tests for ChallengeArchivedOutbox.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class ChallengeArchivedOutboxTest {

    private static final UUID CHALLENGE_ID = UUID.fromString("3f2504e0-4f89-11d3-9a0c-0305e82c3301");
    private static final UUID AUTHOR_ID = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID PERFORMED_BY_USER_ID = UUID.fromString("187be988-ad24-43b7-851e-d3a95bd75e22");
    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-17T15:00:00Z");
    private static final Clock CLOCK = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);

    @Mock
    private OutboxEventRepository outboxEvents;

    private ObjectMapper mapper;
    private ChallengeArchivedOutbox outbox;

    @BeforeEach
    void setUp() {
        mapper = JsonMapper.builder().findAndAddModules().build();
        outbox = new ChallengeArchivedOutbox(outboxEvents, mapper, CLOCK);
    }

    @Test
    void recordsArchivedChallengeEventWithValidPayloadAndEnvelope() throws Exception {
        LocalDateTime archivedAt = LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC);
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(CHALLENGE_ID)
                .authorId(AUTHOR_ID)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.ARCHIVED)
                .archivedAt(archivedAt)
                .build();

        outbox.recordChallengeArchived(challenge, PERFORMED_BY_USER_ID);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).save(captor.capture());

        OutboxEventEntity entity = captor.getValue();
        assertThat(entity.getAggregateType()).isEqualTo(ChallengeArchivedOutbox.AGGREGATE_TYPE_CHALLENGE);
        assertThat(entity.getAggregateId()).isEqualTo(CHALLENGE_ID);
        assertThat(entity.getMessageKey()).isEqualTo(CHALLENGE_ID.toString());
        assertThat(entity.getEventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_ARCHIVED);
        assertThat(entity.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(entity.getCreatedBy()).isEqualTo(PERFORMED_BY_USER_ID);
        assertThat(entity.getCreatedAt()).isEqualTo(archivedAt);
        assertThat(entity.getAttemptCount()).isEqualTo(0);

        Event<?> deserialized = mapper.readValue(entity.getPayload(), Event.class);
        assertThat(deserialized.eventId()).isNotNull();
        assertThat(deserialized.eventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_ARCHIVED);
        assertThat(deserialized.eventVersion()).isEqualTo(1);
        assertThat(deserialized.producer()).isEqualTo("tema-03-challenges-service");
        assertThat(deserialized.timestamp()).isEqualTo(FIXED_INSTANT);

        assertThat(entity.getPayload()).contains("\"challenge_id\":\"3f2504e0-4f89-11d3-9a0c-0305e82c3301\"");
        assertThat(entity.getPayload()).contains("\"performed_by_user_id\":\"187be988-ad24-43b7-851e-d3a95bd75e22\"");
        assertThat(entity.getPayload()).contains("\"archived_at\":\"2026-10-17T15:00:00Z\"");
    }

    @Test
    void fallsBackToAuthorIdWhenPerformedByUserIdIsNull() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(CHALLENGE_ID)
                .authorId(AUTHOR_ID)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.ARCHIVED)
                .build();

        outbox.recordChallengeArchived(challenge, null);

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).save(captor.capture());

        OutboxEventEntity entity = captor.getValue();
        assertThat(entity.getCreatedBy()).isEqualTo(AUTHOR_ID);
        assertThat(entity.getPayload()).doesNotContain("performed_by_user_id");
    }

    @Test
    void gracefullyIgnoresDataIntegrityViolationOnDuplicateEvent() {
        doThrow(new DataIntegrityViolationException("duplicate key"))
                .when(outboxEvents).save(any(OutboxEventEntity.class));

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(CHALLENGE_ID)
                .authorId(AUTHOR_ID)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.ARCHIVED)
                .build();

        outbox.recordChallengeArchived(challenge, PERFORMED_BY_USER_ID);

        verify(outboxEvents).save(any(OutboxEventEntity.class));
    }

    @Test
    void throwsIllegalStateExceptionWhenSerializationFails() throws Exception {
        ObjectMapper brokenMapper = mock(ObjectMapper.class);
        when(brokenMapper.writeValueAsString(any())).thenThrow(mock(JacksonException.class));

        ChallengeArchivedOutbox brokenOutbox = new ChallengeArchivedOutbox(outboxEvents, brokenMapper, CLOCK);

        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(CHALLENGE_ID)
                .authorId(AUTHOR_ID)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.ARCHIVED)
                .build();

        assertThatThrownBy(() -> brokenOutbox.recordChallengeArchived(challenge, PERFORMED_BY_USER_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Failed to serialize outbox event to JSON");
    }

    @Test
    void recordsEventWhenPreviousStatusIsDraft() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(CHALLENGE_ID)
                .authorId(AUTHOR_ID)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.ARCHIVED)
                .build();

        outbox.recordOnArchive(challenge, ChallengeStatus.DRAFT, new CurrentUser(PERFORMED_BY_USER_ID, false, TestOrganizations.TEST_ORGANIZATION));

        verify(outboxEvents).save(any());
    }

    @Test
    void recordsEventWhenPreviousStatusIsPublished() {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(CHALLENGE_ID)
                .authorId(AUTHOR_ID)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.ARCHIVED)
                .build();

        outbox.recordOnArchive(challenge, ChallengeStatus.PUBLISHED, new CurrentUser(PERFORMED_BY_USER_ID, false, TestOrganizations.TEST_ORGANIZATION));

        verify(outboxEvents).save(any());
    }
}
