package ar.edu.utn.frc.tup.p4.tutor.domain;

/**
 * Result of opening a tutor conversation.
 *
 * @param id the conversation identifier, or null when no conversation could be opened
 * @param welcomeMessage the tutor greeting, or null when the provider produced none
 */
@SuppressWarnings("PMD.CommentSize")
public record TutorConversation(String id, String welcomeMessage) {

    /** Outcome used when the conversation could not be opened and the chat continues without it. */
    public static final TutorConversation NONE = new TutorConversation(null, null);
}
