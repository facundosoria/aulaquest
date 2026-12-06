package ar.edu.utn.frc.tup.p4.tutor.web.dto;

import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Tutor message returned to the practical challenge frontend.
 *
 * @param message the tutor response text
 * @param state provider outcome
 * @param conversationId the conversation identifier
 */
public record TutorMessageResponse(String message, TutorState state,
        @JsonProperty("conversation_id") String conversationId) {

    /**
     * Maps the provider-neutral domain message to the public response.
     * @param message the validated domain message
     * @return the public API response
     */
    public static TutorMessageResponse from(TutorMessage message) {
        return new TutorMessageResponse(message.message(), message.state(), message.conversationId());
    }
}
