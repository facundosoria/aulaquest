package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What the evidence says about the edits an agent made in an attempt: each write tool call, how the student treated
 * it, and the events that were the agent's own work and so must not be read as the student's. The classification
 * values are the ones of contract 09.
 *
 * @param matches one entry per write tool call, in the order the server recorded them
 * @param recognizedEventIds client events that were the application of an agent edit
 */
@SuppressWarnings("PMD.CommentSize")
public record AgentEditAnalysis(List<Match> matches, Set<UUID> recognizedEventIds) {

    /** An analysis with nothing in it. */
    public static final AgentEditAnalysis EMPTY = new AgentEditAnalysis(List.of(), Set.of());

    /** Copies the collections so the value stays immutable. */
    public AgentEditAnalysis {
        matches = List.copyOf(matches);
        recognizedEventIds = Set.copyOf(recognizedEventIds);
    }

    /** How the code of a span is classified. */
    public enum Provenance {
        /** An agent edit the student kept as it was. */
        AGENT_APPLIED,
        /** An agent edit the student changed afterwards. */
        AGENT_APPLIED_THEN_EDITED,
        /** An agent edit that was refused, undone or dropped by the policy. */
        DISCARDED,
        /** Text the student wrote. */
        HUMAN,
        /** Text whose origin the evidence cannot tell. */
        UNKNOWN
    }

    /** How a match was established. */
    public enum Basis {
        /** The extension reported the proposal and the student's resolution. */
        RESOLUTION_EVENTS,
        /** The editor events were correlated with the tool call by file, time window and fingerprint. */
        CONTENT_CORRELATION,
        /** Nothing could be tied to the call. */
        NONE
    }

    /**
     * A write tool call the server recorded.
     *
     * @param eventId the AI_TOOL_CALL event
     * @param sessionId the session it belongs to
     * @param at when the server stored it
     * @param stepId the step that asked for the tool
     * @param turnId the turn the step belongs to
     * @param toolCallId the identity of the call inside its turn
     * @param toolName the tool
     * @param path the file it changes
     * @param patchSha256 hash of the patch
     * @param linesAdded lines the patch adds
     * @param linesRemoved lines the patch removes
     * @param fingerprints fingerprints of the added text
     * @param allowed whether the policy let the call through
     * @param kind what the tool does: READ, LIST, EDIT, COMMAND or OTHER
     * @param command the command of a COMMAND call, or an empty text
     */
    public record ToolCall(UUID eventId, UUID sessionId, Instant at, String stepId, String turnId,
            String toolCallId, String toolName, String path, String patchSha256, int linesAdded, int linesRemoved,
            List<String> fingerprints, boolean allowed, String kind, String command) {

        /** Copies the list so the value stays immutable. */
        public ToolCall {
            fingerprints = List.copyOf(fingerprints);
        }
    }

    /**
     * A client event that shows what happened to the files.
     *
     * @param eventId the event
     * @param sessionId the session it belongs to
     * @param seq its sequence in the client stream
     * @param at when the server stored its batch
     * @param type FILE_CHANGED, EDITOR_PASTE, EDITOR_INSERTION, AGENT_EDIT_REVERTED, AGENT_EDIT_PROPOSED or
     *             AGENT_EDIT_RESOLVED
     * @param path the file it refers to
     * @param op the file operation of a FILE_CHANGED
     * @param linesAdded lines added
     * @param linesRemoved lines removed
     * @param hash the hash of the text of an insertion or paste, or the fingerprint of a revert
     * @param turnId the turn of a proposal or resolution
     * @param toolCallId the call of a proposal or resolution
     * @param patchSha256 the patch of a proposal
     * @param resolution ACCEPTED, REJECTED or MODIFIED for a resolution
     */
    public record ClientEvent(UUID eventId, UUID sessionId, long seq, Instant at, String type, String path,
            String op, int linesAdded, int linesRemoved, String hash, String turnId, String toolCallId,
            String patchSha256, String resolution) {
    }

    /**
     * The outcome for one write tool call.
     *
     * @param call the call
     * @param classification how the student treated the edit
     * @param basis how the classification was established
     * @param appliedEventId the editor event that applied the edit, or null
     * @param matchedInsertionSeq the sequence of the matched editor insertion, or null
     * @param revertEventId the event that undid the edit, or null
     * @param pastedAfterRevert whether outside text entered the file after the edit was undone
     * @param pasteAfterRevertEventId the paste or insertion that followed the undo, or null
     */
    public record Match(ToolCall call, Provenance classification, Basis basis, UUID appliedEventId,
            Long matchedInsertionSeq, UUID revertEventId, boolean pastedAfterRevert,
            UUID pasteAfterRevertEventId) {
    }
}
