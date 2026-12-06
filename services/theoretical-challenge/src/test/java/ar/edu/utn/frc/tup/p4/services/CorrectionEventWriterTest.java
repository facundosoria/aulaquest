package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeRectificationEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.events.OutboxEventWriter;
import ar.edu.utn.frc.tup.p4.events.PlatformEventProperties;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CorrectionEventWriterTest {

    private static final Instant CLOSED_AT = Instant.parse("2026-10-03T14:00:00Z");

    private final OutboxEventRepository repository = mock(OutboxEventRepository.class);
    private final ContentRepository contents = mock(ContentRepository.class);
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final PlatformEventProperties properties = new PlatformEventProperties();
    {
        // HU112: every evaluation of these tests belongs to a primary test content.
        when(contents.findOrganizationIdById(any())).thenReturn(Optional.of(TestOrganizations.PRIMARY));
    }

    private final CorrectionEventWriter writer =
            new CorrectionEventWriter(new OutboxEventWriter(repository, mapper, properties), properties, contents);

    @Test
    @DisplayName("G04-HU82 / issue #66: ATTEMPT_FINALIZED lleva submitted_at con el cierre real, no el del outbox")
    void attemptFinalizedCarriesTheRealSubmissionInstant() {
        when(repository.save(any(OutboxEventEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        final UUID attemptId = UUID.randomUUID();
        final EvaluationEntity evaluation = EvaluationEntity.builder()
                .id(UUID.randomUUID()).deliveryId(attemptId).closedAt(CLOSED_AT).build();

        final OutboxEventEntity row = writer.writeAttemptFinalized(evaluation);

        final JsonNode envelope = mapper.readTree(row.getPayload());
        assertThat(envelope.path("payload").path("attempt_id").asText()).isEqualTo(attemptId.toString());
        assertThat(envelope.path("payload").path("submitted_at").asText()).isEqualTo("2026-10-03T14:00:00Z");
        assertThat(envelope.path("timestamp").asText()).isEqualTo("2026-10-03T13:59:59.999999Z");
        assertThat(envelope.path("event_version").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU54 (contrato v0.4 §5.2): CHALLENGE_GRADE_RECTIFIED lleva la revision, las dos notas y el asiento")
    void gradeRectifiedCarriesTheRevisionAndTheAudit() {
        when(repository.save(any(OutboxEventEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        final UUID attemptId = UUID.randomUUID();
        final EvaluationEntity evaluation = EvaluationEntity.builder()
                .id(UUID.randomUUID()).deliveryId(attemptId).closedAt(CLOSED_AT).build();
        final Instant rectifiedAt = Instant.parse("2026-10-19T15:10:00Z");
        final GradeRectificationEntity rectification = GradeRectificationEntity.builder()
                .id(UUID.randomUUID()).evaluationId(evaluation.getId()).gradeRevision(2)
                .previousGrade(new BigDecimal("60.00")).newGrade(new BigDecimal("80.50"))
                .origin(RectificationOrigin.MANUAL_UPDATE).reason("Se contemplo el punto 3").actorId("42")
                .itemsSnapshot("[]").rectifiedAt(rectifiedAt).build();

        final OutboxEventEntity row = writer.writeGradeRectified(evaluation, rectification);

        final JsonNode envelope = mapper.readTree(row.getPayload());
        final JsonNode payload = envelope.path("payload");
        assertThat(row.getKafkaKey()).isEqualTo(attemptId.toString());
        assertThat(envelope.path("event_type").asText()).isEqualTo("CHALLENGE_GRADE_RECTIFIED");
        assertThat(envelope.path("timestamp").asText()).isEqualTo("2026-10-19T15:10:00Z");
        assertThat(payload.path("attempt_id").asText()).isEqualTo(attemptId.toString());
        assertThat(payload.path("grade_revision").asInt()).isEqualTo(2);
        assertThat(payload.path("previous_quality").decimalValue()).isEqualByComparingTo("60.00");
        assertThat(payload.path("quality").decimalValue()).isEqualByComparingTo("80.50");
        assertThat(payload.path("audit_id").asText()).isEqualTo(rectification.getId().toString());
        assertThat(payload.path("performed_by_user_id").asText()).isEqualTo("42");
        assertThat(payload.path("rectified_at").asText()).isEqualTo("2026-10-19T15:10:00Z");
    }
}
