package ar.edu.utn.frc.tup.p4.tutor.domain;

import java.util.List;
import java.util.UUID;

/**
 * What the {@code AI_REQUEST} v2 event records about a question besides its text (contract 08). Payload keys
 * keep the camelCase event convention.
 *
 * @param aiPolicy effective policy of the attempt
 * @param attemptMode {@code PRACTICE} or {@code ASSESSMENT}
 * @param hintStep tutor hint step 1..4, or null when the question is not a tutor hint
 * @param intentLabel local intent classification, see {@link AiIntentClassifier}
 * @param client {@code tutor-extension} or {@code copilot}
 * @param initiator who started the step: {@code STUDENT}, {@code AGENT} or {@code AUXILIARY}; null for the tutor
 * @param contextFiles attached files as path and hash; null for the tutor
 * @param turnId agent turn the step belongs to, null when the step has none
 * @param continuation true for a step after the first of a turn (its question is in the first step); null for the
 *     tutor, which has no turns
 * @param editorContext the editor block the extension put before the question, as facts and never as content;
 *     null when the message has none
 */
@SuppressWarnings("PMD.CommentSize")
public record AiRequestEvidence(String aiPolicy, String attemptMode, Integer hintStep, String intentLabel,
        String client, String initiator, List<ContextFile> contextFiles, UUID turnId, Boolean continuation,
        EditorContext editorContext) {

    /** Client label of the own tutor panel. */
    public static final String CLIENT_TUTOR = "tutor-extension";

    /** Client label of the tpi.assistant extension of the IDE (plan B). */
    public static final String CLIENT_ASSISTANT = "tpi-assistant";

    /**
     * Creates the evidence of a request that does not belong to an assistant turn.
     * @param policy effective policy of the attempt
     * @param mode {@code PRACTICE} or {@code ASSESSMENT}
     * @param hint tutor hint step, or null
     * @param intent local intent classification
     * @param clientLabel client label
     * @param starter who started the step, or null
     * @param files attached files, or null
     */
    public AiRequestEvidence(String policy, String mode, Integer hint, String intent,
            String clientLabel, String starter, List<ContextFile> files) {
        this(policy, mode, hint, intent, clientLabel, starter, files, null, null, null);
    }

    /**
     * What the editor block of a message says, without the file content.
     * @param activePath file open in the editor
     * @param line cursor line, or null when the block does not name one
     * @param neighbourFiles how many other files of the same folder the block listed
     * @param contentSha256 hash of the file text the block carried, or null when there was no text
     * @param contentLines number of lines of that text, or null when there was no text
     */
    public record EditorContext(String activePath, Integer line, int neighbourFiles, String contentSha256,
            Integer contentLines) {
    }

    /**
     * A file attached as context, identified by path and content hash, never by content.
     * @param path repository path
     * @param sha256 hash of the content that was sent
     */
    public record ContextFile(String path, String sha256) {
    }
}
