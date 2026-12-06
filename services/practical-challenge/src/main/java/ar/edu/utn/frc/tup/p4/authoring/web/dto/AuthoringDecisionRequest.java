package ar.edu.utn.frc.tup.p4.authoring.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/**
 * Professor decision on a proposal.
 * @param decision ACCEPT or REJECT
 * @param acceptedPaths paths selected by the professor
 */
public record AuthoringDecisionRequest(
        @NotBlank @JsonProperty("decision") String decision,
        @JsonProperty("accepted_paths") List<String> acceptedPaths) {

    /**
     * Copies the paths so the request cannot be mutated through the list.
     */
    public AuthoringDecisionRequest {
        acceptedPaths = immutable(acceptedPaths);
    }

    private static List<String> immutable(List<String> paths) {
        return paths == null ? null : List.copyOf(paths);
    }
}
