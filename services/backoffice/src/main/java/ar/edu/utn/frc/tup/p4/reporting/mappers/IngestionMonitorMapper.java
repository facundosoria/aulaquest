package ar.edu.utn.frc.tup.p4.reporting.mappers;

import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestedEventDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionScope;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionFailure;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.EventCourseResolver;
import lombok.RequiredArgsConstructor;
import org.modelmapper.ModelMapper;
import org.springframework.stereotype.Component;

/**
 * Maps the rows of the ingestion monitor to their DTOs: the accepted events
 * of the history and the failures (V155).
 */
@Component
@RequiredArgsConstructor
public class IngestionMonitorMapper {

    /** Entity to DTO mapping of the events, as the latest-events endpoint does. */
    private final ModelMapper modelMapper;

    /** Course and challenge of each event; no course means a platform event. */
    private final EventCourseResolver eventCourseResolver;

    // Same mapping as IngestionReportServiceImpl#toDto, so an event reads the
    // same in the latest events and in the history.
    /**
     * Maps an accepted event without its payload: course, scope, challenge.
     *
     * @param event accepted event
     * @return the DTO
     */
    public IngestedEventDto toEventDto(IngestedEvent event) {
        IngestedEventDto dto = modelMapper.map(event, IngestedEventDto.class);
        String courseId = eventCourseResolver.courseIdOf(event.getPayload());
        dto.setCourseId(courseId);
        dto.setScope(courseId == null ? IngestionScope.PLATFORM : IngestionScope.COURSE);
        dto.setChallengeId(eventCourseResolver.challengeIdOf(event.getPayload()));
        return dto;
    }

    // Written by hand: the partition and offset are named after Kafka in the
    // entity (kafkaPartition, kafkaOffset, as their columns) and plainly in
    // the DTO, which ModelMapper would leave at 0 without telling.
    /**
     * Maps a failure.
     *
     * @param failure recorded failure
     * @return the DTO
     */
    public IngestionFailureDto toFailureDto(IngestionFailure failure) {
        return IngestionFailureDto.builder()
                .id(failure.getId())
                .sourceTeam(failure.getSourceTeam())
                .topic(failure.getTopic())
                .partition(failure.getKafkaPartition())
                .offset(failure.getKafkaOffset())
                .recordKey(failure.getRecordKey())
                .eventId(failure.getEventId())
                .eventType(failure.getEventType())
                .producer(failure.getProducer())
                .consumer(failure.getConsumer())
                .stage(failure.getStage())
                .reasonCode(failure.getReasonCode())
                .detail(failure.getDetail())
                .deadLettered(failure.isDeadLettered())
                .attempts(failure.getAttempts())
                .status(failure.getStatus())
                .failedAt(failure.getFailedAt())
                .recoveredAt(failure.getRecoveredAt())
                .build();
    }
}
