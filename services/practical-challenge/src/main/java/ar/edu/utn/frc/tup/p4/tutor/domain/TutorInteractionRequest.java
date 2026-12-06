package ar.edu.utn.frc.tup.p4.tutor.domain;

import java.util.List;
import java.util.UUID;

/**
 * Logical tutor request with stable upstream identity and optional language header.
 *
 * @param attemptId owning attempt
 * @param studentId authenticated student
 * @param content question
 * @param upstreamKey stable provider identity
 * @param sessionId assessment session, or null
 * @param clientRequestId desktop identity, or null
 * @param acceptLanguage preferred language header, or null
 * @param documentIds material selected for this message, sent once and never persisted, or null
 * @param codeFiles code the client attached for this turn, sent once and never persisted, or null
 */
@SuppressWarnings("PMD.CommentSize")
public record TutorInteractionRequest(String attemptId, String studentId, String content,
        UUID upstreamKey, UUID sessionId, UUID clientRequestId, String acceptLanguage,
        List<String> documentIds, List<TutorChallengeContext.CodeFile> codeFiles) {

    /**
     * Backward-compatible constructor without the material selection.
     * @param attemptId owning attempt
     * @param studentId authenticated student
     * @param content question
     * @param upstreamKey stable provider identity
     * @param sessionId assessment session, or null
     * @param clientRequestId desktop identity, or null
     * @param acceptLanguage preferred language header, or null
     */
    @SuppressWarnings("PMD.CommentSize")
    public TutorInteractionRequest(String attemptId, String studentId, String content,
            UUID upstreamKey, UUID sessionId, UUID clientRequestId, String acceptLanguage) {
        this(attemptId, studentId, content, upstreamKey, sessionId, clientRequestId, acceptLanguage, null, null);
    }

    /**
     * Backward-compatible constructor without the language header.
     * @param attemptId owning attempt
     * @param studentId authenticated student
     * @param content question
     * @param upstreamKey stable provider identity
     * @param sessionId assessment session, or null
     * @param clientRequestId desktop identity, or null
     */
    @SuppressWarnings("PMD.CommentSize")
    public TutorInteractionRequest(String attemptId, String studentId, String content,
            UUID upstreamKey, UUID sessionId, UUID clientRequestId) {
        this(attemptId, studentId, content, upstreamKey, sessionId, clientRequestId, null);
    }
}
