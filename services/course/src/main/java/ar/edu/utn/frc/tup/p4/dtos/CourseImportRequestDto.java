package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Body of {@code POST /course-imports}.
 *
 * @param importId client-generated idempotency identifier of the import
 * @param payload canonical course document
 */
public record CourseImportRequestDto(
        @JsonProperty("import_id") UUID importId,
        CourseImportPayloadDto payload) {
}
