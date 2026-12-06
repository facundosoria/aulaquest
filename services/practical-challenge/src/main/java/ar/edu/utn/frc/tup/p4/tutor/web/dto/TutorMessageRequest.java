package ar.edu.utn.frc.tup.p4.tutor.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Student question submitted from the practical challenge workspace.
 * Unknown fields are ignored; context and risk are resolved server side.
 *
 * @param content the required question text
 * @param documentIds optional picked material (1 to 100 ids), not stored
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TutorMessageRequest(
        @NotBlank(message = "The message content is required")
        @Size(max = MAX_CONTENT_LENGTH, message = "The message content must not exceed 2000 characters")
        String content,
        @JsonProperty("document_ids") List<String> documentIds) {

    /**
     * Maximum number of characters accepted in a student question.
     */
    public static final int MAX_CONTENT_LENGTH = 2000;

}
