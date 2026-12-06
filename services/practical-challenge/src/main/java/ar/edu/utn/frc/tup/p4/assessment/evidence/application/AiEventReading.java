package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assistant.application.EditorContextExtractor;

import tools.jackson.databind.JsonNode;

/**
 * The rules every reader of the AI events shares, so the events written before the slim format (a request for every
 * step, the editor block inside the question, no tool kind) and the ones written now read the same way.
 */
@SuppressWarnings("PMD.CommentSize")
public final class AiEventReading {

    /** Payload field with who started a step. */
    private static final String INITIATOR = "initiator";

    /** Payload field with the text of a request. */
    private static final String MESSAGE = "message";

    private AiEventReading() {
    }

    /**
     * Whether an {@code AI_REQUEST} is something the student asked. A step the agent took after a tool result, with
     * or without the continuation mark, and a request without text are not.
     *
     * @param request payload of the request
     * @return true when the student wrote the question of this request
     */
    public static boolean isStudentRequest(JsonNode request) {
        boolean student = !request.has(INITIATOR) || "STUDENT".equals(request.path(INITIATOR).asString(""));
        return student && !request.path("continuation").asBoolean(false) && !request.path(MESSAGE).asString("").isBlank();
    }

    /**
     * The kind of a tool call, taken from the event when it has one and from the tool name when it is older.
     *
     * @param toolCall payload of an {@code AI_TOOL_CALL}
     * @return {@code READ}, {@code LIST}, {@code EDIT}, {@code COMMAND} or {@code OTHER}
     */
    public static String toolKind(JsonNode toolCall) {
        String kind = toolCall.path("kind").asString("");
        return kind.isBlank() ? AiEvidenceTypes.kindOf(toolCall.path("toolName").asString("")) : kind;
    }

    /**
     * Whether the request carried the editor of the student: the facts the slim format keeps, or the block an older
     * event left inside the message.
     *
     * @param request payload of an {@code AI_REQUEST}
     * @return true when the request had an editor context
     */
    public static boolean hasEditorContext(JsonNode request) {
        return request.has("editorContext")
                || EditorContextExtractor.split(request.path(MESSAGE).asString("")).context() != null;
    }

    /**
     * What the student wrote: the message without the editor block an older event kept inside it.
     *
     * @param request payload of an {@code AI_REQUEST}
     * @return the question, or an empty text
     */
    public static String questionOf(JsonNode request) {
        return EditorContextExtractor.split(request.path(MESSAGE).asString("")).question();
    }
}
