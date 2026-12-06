package ar.edu.utn.frc.tup.p4.administration.mappers;

import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditEntryDto;
import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** Maps persisted audit snapshots without reconstructing historical state. */
@Component
@NoArgsConstructor
public class AuditEntryMapper {

    /** Maps each response field from the stored entry.
     * @param row persisted entry
     * @return response entry, or null for null input
     */
    public AuditEntryDto toDto(AuditEntry row) {
        if (row == null) {
            return null;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("resource", row.getEntityKey());
        payload.put("reason", row.getReason());
        payload.put("value", row.getNewValue());
        return AuditEntryDto.builder()
                .eventId(row.getId() == null ? null : row.getId().toString())
                .occurredAt(row.getOccurredAt() == null ? null : row.getOccurredAt().toString())
                .eventType(row.getEventType()).entityType(row.getEntityType())
                .entityKey(row.getEntityKey()).summaryLabel(row.getEntityLabel())
                .actorId(row.getActorId()).actorName(row.getActorName()).role(row.getActorRole())
                .actorKind(row.getActorKind())
                .correlationId(row.getCorrelationId()).source(row.getSource())
                .reason(row.getReason()).courseId(row.getCourseId())
                .oldValue(row.getOldValue()).newValue(row.getNewValue()).payload(payload).build();
    }
}
