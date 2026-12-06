package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

/**
 * The bounded identity of a timeline fact (CON-502): the subject it refers to and the few
 * counts that tell two facts of the same type apart.
 *
 * <p>It exists so the list can answer "which file, which command, which ref" without opening
 * the detail. It is deliberately narrow: it never carries the stored content of the fact (a
 * diff, a pasted text, a terminal chunk or an AI message). That content stays in the
 * authorized, lazy payload read. {@code subject} is capped by the derivation.
 *
 * @param subject the file path, command, ref or platform the fact refers to, or null
 * @param detail a catalog code that qualifies the subject (a file op, a run kind, a version)
 * @param addedLines lines added by a file change or a push
 * @param removedLines lines removed by a file change or a push
 * @param lines lines copied by a clipboard copy
 * @param characters characters copied by a clipboard copy
 * @param bytes recorded size of a clipboard paste
 * @param applied whether the agent applied a pasted block to the document
 * @param launchedBy who launched a run, STUDENT or AGENT, when the client says so
 * @param turnId the agent turn an AI event belongs to, or null (only AI request, response, tool call and
 *        turn finished events carry it)
 * @param continuation whether an AI event is a further step of an already open agent turn, null for the
 *        events that are not part of a turn
 * @param toolCallId the agent tool call a tool call, an agent edit or an agent command belongs to, or null; it
 *        lets the list show the call, its proposal, its resolution and its command as one action
 * @param toolKind the kind of an agent tool call (READ, LIST, SEARCH, EDIT, COMMAND), or null for the others
 */
@SuppressWarnings("PMD.CommentSize")
public record TimelinePreview(String subject, String detail, Integer addedLines, Integer removedLines,
        Integer lines, Integer characters, Integer bytes, Boolean applied, String launchedBy, String turnId,
        Boolean continuation, String toolCallId, String toolKind) {

    /** The empty preview: a type without an identity worth showing in the list. */
    public static final TimelinePreview NONE =
            new TimelinePreview(null, null, null, null, null, null, null, null, null, null, null, null, null);

    /**
     * Names the agent turn of an AI event.
     * @param turn the turn, or null when the event does not name one
     * @param isContinuation whether the event is a further step of an open turn
     * @return the same preview with the turn
     */
    public TimelinePreview withTurn(String turn, Boolean isContinuation) {
        return new TimelinePreview(subject, detail, addedLines, removedLines, lines, characters, bytes, applied,
                launchedBy, turn, isContinuation, toolCallId, toolKind);
    }

    /**
     * Names the agent tool call of an event.
     * @param callId the tool call, or null when the event does not name one
     * @param kind the kind of the tool call, or null when the event is not the call itself
     * @return the same preview with the tool call
     */
    public TimelinePreview withToolCall(String callId, String kind) {
        return new TimelinePreview(subject, detail, addedLines, removedLines, lines, characters, bytes, applied,
                launchedBy, turnId, continuation, callId, kind);
    }

    /**
     * Whether there is nothing to show.
     * @return true when every member is absent
     */
    public boolean isEmpty() {
        return subject == null && detail == null && addedLines == null && removedLines == null
                && lines == null && characters == null && bytes == null && applied == null && launchedBy == null
                && turnId == null && !Boolean.TRUE.equals(continuation) && toolCallId == null && toolKind == null;
    }
}
