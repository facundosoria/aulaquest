package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelinePreview;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The bounded identity of a timeline fact on the wire (CON-502).
 *
 * <p>It is present only when the fact has an identity worth showing in the list, so a type
 * without one keeps the wire response small. It never carries the stored content of the fact.
 *
 * @param subject the file path, command, ref or platform the fact refers to
 * @param detail a catalog code that qualifies the subject
 * @param addedLines lines added by a file change or a push
 * @param removedLines lines removed by a file change or a push
 * @param lines lines copied by a clipboard copy
 * @param characters characters copied by a clipboard copy
 * @param bytes recorded size of a clipboard paste
 * @param applied whether the agent applied a pasted block to the document
 * @param launchedBy who launched a run, STUDENT or AGENT, when the client says so
 * @param turnId the agent turn an AI event belongs to, absent for the other events
 * @param continuation whether an AI event is a further step of an open agent turn, absent for the other events
 * @param toolCallId the agent tool call of a tool call, an agent edit or an agent command, absent for the others
 * @param toolKind the kind of an agent tool call (READ, LIST, SEARCH, EDIT, COMMAND), absent for the others
 */
@SuppressWarnings("PMD.CommentSize")
public record TimelinePreviewResponse(
        String subject,
        String detail,
        @JsonProperty("added_lines") Integer addedLines,
        @JsonProperty("removed_lines") Integer removedLines,
        Integer lines,
        Integer characters,
        Integer bytes,
        Boolean applied,
        @JsonProperty("launched_by") String launchedBy,
        @JsonProperty("turn_id") String turnId,
        Boolean continuation,
        @JsonProperty("tool_call_id") String toolCallId,
        @JsonProperty("tool_kind") String toolKind) {

    /**
     * Maps the domain preview to the wire response.
     * @param preview the domain preview, or null
     * @return the wire response, or null when there is nothing to show
     */
    public static TimelinePreviewResponse from(TimelinePreview preview) {
        if (preview == null || preview.isEmpty()) {
            return null;
        }
        return new TimelinePreviewResponse(preview.subject(), preview.detail(), preview.addedLines(),
                preview.removedLines(), preview.lines(), preview.characters(), preview.bytes(), preview.applied(),
                preview.launchedBy(), preview.turnId(), preview.continuation(), preview.toolCallId(),
                preview.toolKind());
    }
}
