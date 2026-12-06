package ar.edu.utn.frc.tup.p4.tutor.domain;
import java.util.List;
import java.util.UUID;

/**
 * Port used to interact with the configured tutor provider.
 * The current adapter is in-process; a future HTTP adapter can implement the
 * same contract without changing the application service.
 */
public interface TutorMessageClient {

    /**
     * Sends a validated question and its safe context to the tutor.
     * @param command the question and context
     * @return the tutor response
     */
    TutorMessage sendMessage(TutorMessageCommand command);

    /**
     * Sends a question using an upstream identity retained on retries.
     * @param command trusted question context
     * @param idempotencyKey stable upstream request key
     * @return tutor response
     */
    default TutorMessage sendMessage(TutorMessageCommand command, UUID idempotencyKey) {
        return sendMessage(command);
    }

    /**
     * Opens a conversation so the tutor greets the learner before the first question.
     * @param command trusted conversation context
     * @param idempotencyKey stable key: retries return the same conversation
     * @return the conversation and its optional welcome message
     */
    TutorConversation createConversation(TutorConversationCommand command, UUID idempotencyKey);

    /**
     * Lists the course documents the learner can pick as tutor material.
     * Providers without a catalogue offer none: the whole scope is used.
     * @param query trusted learner, cohort and optional section
     * @return the available documents, possibly empty
     */
    default List<TutorMaterial> listMaterials(TutorMaterialsQuery query) {
        return List.of();
    }
}
