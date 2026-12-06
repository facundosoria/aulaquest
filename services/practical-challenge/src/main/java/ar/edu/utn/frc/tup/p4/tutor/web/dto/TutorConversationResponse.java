package ar.edu.utn.frc.tup.p4.tutor.web.dto;

import ar.edu.utn.frc.tup.p4.tutor.domain.TutorConversation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Tutor conversation returned to the desktop when its chat opens. Both fields
 * are omitted when there is nothing to show: the chat then works as before.
 *
 * @param conversationId the conversation identifier, absent when none could be opened
 * @param welcomeMessage the tutor greeting, absent when the attempt already had a conversation
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record TutorConversationResponse(@JsonProperty("conversation_id") String conversationId,
        @JsonProperty("welcome_message") String welcomeMessage) {

    /**
     * Maps the provider-neutral domain conversation to the public response.
     * @param conversation the opened conversation
     * @return the public API response
     */
    public static TutorConversationResponse from(TutorConversation conversation) {
        return new TutorConversationResponse(conversation.id(), conversation.welcomeMessage());
    }
}
