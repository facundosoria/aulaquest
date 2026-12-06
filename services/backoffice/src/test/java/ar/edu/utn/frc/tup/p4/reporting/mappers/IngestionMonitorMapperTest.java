package ar.edu.utn.frc.tup.p4.reporting.mappers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStage;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureStatus;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionScope;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionFailure;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.EventCourseResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.modelmapper.ModelMapper;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("unit")
class IngestionMonitorMapperTest {

    private static final OffsetDateTime FAILED_AT = OffsetDateTime.parse("2026-10-28T10:00:00Z");

    @Test
    @DisplayName("An event maps field by field, with its row id, course, COURSE scope and challenge")
    void toEventDto_courseEvent_mapsEveryField() {
        // GIVEN
        EventCourseResolver resolver = mock(EventCourseResolver.class);
        IngestedEvent event = new IngestedEvent();
        UUID id = UUID.randomUUID();
        event.setId(id);
        event.setEventId("evt-1");
        event.setSourceTeam("T03");
        event.setTopic("challenges.events");
        event.setEventType("CHALLENGE_COMPLETED");
        event.setProducer("tema-03-desafios");
        event.setOccurredAt(FAILED_AT.minusMinutes(1));
        event.setReceivedAt(FAILED_AT);
        event.setPayload("{\"course_id\":\"c-1\",\"challenge_id\":\"ch-1\"}");
        when(resolver.courseIdOf(event.getPayload())).thenReturn("c-1");
        when(resolver.challengeIdOf(event.getPayload())).thenReturn("ch-1");

        // WHEN
        IngestedEventDto dto = new IngestionMonitorMapper(new ModelMapper(), resolver).toEventDto(event);

        // THEN
        assertEquals(id, dto.getId());
        assertEquals("evt-1", dto.getEventId());
        assertEquals("T03", dto.getSourceTeam());
        assertEquals("challenges.events", dto.getTopic());
        assertEquals("CHALLENGE_COMPLETED", dto.getEventType());
        assertEquals("tema-03-desafios", dto.getProducer());
        assertEquals(FAILED_AT.minusMinutes(1), dto.getOccurredAt());
        assertEquals(FAILED_AT, dto.getReceivedAt());
        assertEquals("c-1", dto.getCourseId());
        assertEquals(IngestionScope.COURSE, dto.getScope());
        assertEquals("ch-1", dto.getChallengeId());
    }

    @Test
    @DisplayName("An event without course is of the platform")
    void toEventDto_withoutCourse_isPlatform() {
        // GIVEN
        IngestedEvent event = new IngestedEvent();
        event.setPayload("{}");

        // WHEN
        IngestedEventDto dto = new IngestionMonitorMapper(new ModelMapper(), mock(EventCourseResolver.class))
                .toEventDto(event);

        // THEN
        assertNull(dto.getCourseId());
        assertEquals(IngestionScope.PLATFORM, dto.getScope());
        assertNull(dto.getChallengeId());
    }

    @Test
    @DisplayName("A failure maps field by field, partition and offset included")
    void toFailureDto_mapsEveryField() {
        // GIVEN
        IngestionFailure failure = new IngestionFailure();
        UUID id = UUID.randomUUID();
        failure.setId(id);
        failure.setSourceTeam("T02");
        failure.setTopic("courses.events");
        failure.setKafkaPartition(4);
        failure.setKafkaOffset(1234L);
        failure.setRecordKey("c-9");
        failure.setEventId("evt-2");
        failure.setEventType("SURVEY_SUBMITTED");
        failure.setProducer("tema-02-cursos");
        failure.setConsumer("courses-lifecycle-consumer");
        failure.setStage(IngestionFailureStage.PAYLOAD);
        failure.setReasonCode(IngestionFailureReason.INVALID_PAYLOAD);
        failure.setDetail("unparseable SURVEY_SUBMITTED payload");
        failure.setDeadLettered(true);
        failure.setAttempts(1);
        failure.setStatus(IngestionFailureStatus.RECOVERED);
        failure.setFailedAt(FAILED_AT);
        failure.setRecoveredAt(FAILED_AT.plusHours(1));

        // WHEN
        IngestionFailureDto dto = new IngestionMonitorMapper(new ModelMapper(), mock(EventCourseResolver.class))
                .toFailureDto(failure);

        // THEN
        assertEquals(id, dto.getId());
        assertEquals("T02", dto.getSourceTeam());
        assertEquals("courses.events", dto.getTopic());
        assertEquals(4, dto.getPartition());
        assertEquals(1234L, dto.getOffset());
        assertEquals("c-9", dto.getRecordKey());
        assertEquals("evt-2", dto.getEventId());
        assertEquals("SURVEY_SUBMITTED", dto.getEventType());
        assertEquals("tema-02-cursos", dto.getProducer());
        assertEquals("courses-lifecycle-consumer", dto.getConsumer());
        assertEquals(IngestionFailureStage.PAYLOAD, dto.getStage());
        assertEquals(IngestionFailureReason.INVALID_PAYLOAD, dto.getReasonCode());
        assertEquals("unparseable SURVEY_SUBMITTED payload", dto.getDetail());
        assertTrue(dto.isDeadLettered());
        assertEquals(1, dto.getAttempts());
        assertEquals(IngestionFailureStatus.RECOVERED, dto.getStatus());
        assertEquals(FAILED_AT, dto.getFailedAt());
        assertEquals(FAILED_AT.plusHours(1), dto.getRecoveredAt());
    }
}
