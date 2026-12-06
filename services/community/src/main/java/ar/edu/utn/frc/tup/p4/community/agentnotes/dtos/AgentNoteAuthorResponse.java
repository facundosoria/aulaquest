package ar.edu.utn.frc.tup.p4.community.agentnotes.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * How the agent signs its notes. It is not a user, so users-service never
 * resolves it.
 *
 * @param displayName name shown on the note
 * @param avatarUrl avatar of the agent, null for now
 */
public record AgentNoteAuthorResponse(
        @JsonProperty("display_name")
        String displayName,
        @JsonProperty("avatar_url")
        String avatarUrl) {

    /** The only agent of the platform. */
    public static final AgentNoteAuthorResponse AGENT = new AgentNoteAuthorResponse("Agente", null);
}
