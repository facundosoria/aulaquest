package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

/**
 * The changes of the code of an attempt, file by file, in the order they were recorded. A step carries the whole
 * state of the file after the change, so the panel never has to apply a diff.
 *
 * @param attemptId the attempt read
 * @param totalSteps how many changes the attempt recorded
 * @param nextCursor where the next page starts, or null on the last page
 * @param files the files of this page, each with its steps in order
 */
@SuppressWarnings("PMD.CommentSize")
public record CodeReplayResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("total_steps") int totalSteps,
        @JsonProperty("next_cursor") String nextCursor,
        @JsonProperty("files") List<FileReplay> files) {

    /**
     * The steps of one file inside a page.
     *
     * @param path the file
     * @param steps its changes, oldest first
     */
    public record FileReplay(
            @JsonProperty("path") String path,
            @JsonProperty("steps") List<Step> steps) {
    }

    /**
     * One change of a file.
     *
     * @param eventId the {@code FILE_CHANGED} event
     * @param at when the client recorded it
     * @param op CREATE, MODIFY or another operation of the agent
     * @param linesAdded lines the agent counted as added
     * @param linesRemoved lines the agent counted as removed
     * @param content the file after the change; null when it was erased
     * @param partial true when the agent cut the recorded text at its limit, so the content is incomplete
     * @param erased true when the payload was erased (CON-008)
     */
    public record Step(
            @JsonProperty("event_id") String eventId,
            @JsonProperty("at") Instant at,
            @JsonProperty("op") String op,
            @JsonProperty("lines_added") int linesAdded,
            @JsonProperty("lines_removed") int linesRemoved,
            @JsonProperty("content") String content,
            @JsonProperty("partial") boolean partial,
            @JsonProperty("erased") boolean erased) {
    }
}
