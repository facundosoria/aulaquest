package ar.edu.utn.frc.tup.p4.tutor.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Tutor conversation session returned to the practical challenge frontend.
 *
 * @param attemptId the attempt identifier
 * @param sessionId the conversation session identifier
 */
public record TutorSessionResponse(@JsonProperty("attempt_id") String attemptId,
        @JsonProperty("session_id") String sessionId) {
}
