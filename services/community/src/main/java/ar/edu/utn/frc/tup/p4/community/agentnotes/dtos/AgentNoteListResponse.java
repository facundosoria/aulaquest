package ar.edu.utn.frc.tup.p4.community.agentnotes.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Agent notes of a thread, read on their own while some are pending.
 *
 * @param items notes of the thread, oldest first
 */
public record AgentNoteListResponse(
        @JsonProperty("items")
        List<AgentNoteResponse> items) {
}
