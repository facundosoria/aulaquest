package ar.edu.utn.frc.tup.p4.administration.dtos.identity;

import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;
import java.util.UUID;

/**
 * Audit snapshot read from the organization's persisted audit entries.
 * Retains the existing response fields and T01 aliases for compatibility.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class AuditEntryDto {

    // Written in snake_case, like every body this service answers; the
    // camelCase aliases keep reading T01 until it ships its snake_case wire.
    /** Identificador unico del evento de auditoria. */
    @JsonProperty("event_id")
    @JsonAlias("eventId")
    private String eventId;

    /** Tipo de evento, por ejemplo ParameterChanged. */
    @JsonProperty("event_type")
    @JsonAlias("eventType")
    private String eventType;

    /** Marca temporal del evento en ISO 8601. */
    @JsonProperty("occurred_at")
    @JsonAlias("occurredAt")
    private String occurredAt;

    /** Identificador de correlacion de la operacion. */
    @JsonProperty("correlation_id")
    @JsonAlias("correlationId")
    private String correlationId;

    /** Identificador del actor que origino la operacion. */
    @JsonProperty("actor_id")
    @JsonAlias("actorId")
    private String actorId;

    /** Rol con el que actuo el actor. */
    private String role;

    /** Servicio que origino el evento. */
    private String source;

    /** Detalle especifico del evento (operacion, recurso, resultado). */
    private Map<String, Object> payload;

    // The fields below give the front a Before / After view without reading
    // the payload (HU20, S3-13). T01 does not send them, so they have no alias.
    /** Kind of entity the entry is about. */
    @JsonProperty("entity_type")
    @Schema(description = "Kind of audited entity", example = AuditEntityTypes.GLOBAL_PARAMETER)
    private String entityType;

    /** Readable key of the entity, never a UUID. */
    @JsonProperty("entity_key")
    @Schema(description = "Readable key of the audited entity, never a UUID", example = "PAR-12")
    private String entityKey;

    /** Stored entity label at the time of the action. */
    @JsonProperty("summary_label")
    @Schema(description = "Historical name of the audited entity at the time of the action; "
            + "as stored in the audit entry",
            example = "Vidas del alumno")
    private String summaryLabel;

    /** Reason supplied for the action. */
    @Schema(description = "Stored reason for the audited action")
    private String reason;

    /** Actor origin reported for the action. */
    @JsonProperty("actor_kind")
    @Schema(description = "Kind of actor that originated the action",
            allowableValues = {"PERSON", "SERVICE", "SYSTEM"})
    private String actorKind;

    /** Actor name at the time of the action. */
    @JsonProperty("actor_name")
    @Schema(description = "Historical actor name, when available")
    private String actorName;

    /** Course associated with the action, when applicable. */
    @JsonProperty("course_id")
    @Schema(description = "Course UUID, or null when not applicable")
    private UUID courseId;

    /** Value before the change, as structured JSON; null when the entity was created. */
    @JsonProperty("old_value")
    @Schema(description = "Value before the change as JSON (number, text, object or list); "
            + "null when the action created the entity", example = "{\"initial_lives\": 3, \"max_lives\": 3}")
    private Object oldValue;

    /** Value after the change, as structured JSON. */
    @JsonProperty("new_value")
    @Schema(description = "Value after the change as JSON (number, text, object or list)",
            example = "{\"initial_lives\": 5, \"max_lives\": 5}")
    private Object newValue;
}
