package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** Versioned developer-owned technology entry used by authoring clients.
 * @param id stable identity
 * @param version identity version
 * @param technology technology name
 * @param framework optional framework
 * @param runtime runtime name; the toolchain that builds or runs it, not where it executes
 * @param supportedRoles actor authorization roles
 * @param executionRoles execution roles
 * @param capabilities selectable capabilities
 * @param available whether the deployment can select it
 * @param availabilityReason why it is unavailable, when applicable
 * @param language challenge language code (the {@code language} of a challenge), null for a framework entry
 * @param displayName human name of the entry
 * @param extensions source extensions without the dot; empty unless an available language
 * @param defaultFile file a one-string solution takes; null unless an available language
 * @param availableFrontendKinds frontend kinds a challenge of this language can offer, with a resolvable
 *        template; empty unless an available language
 * @param evaluation rubric metadata; null unless an available language
 * @param challengeTypes whether each creatable challenge type and frontend combination of the language is accepted
 *        right now; empty when the language is unavailable or creation would refuse every combination
 */
@SuppressWarnings("PMD.CommentSize")
public record PracticalTechnologyResponse(
        @JsonProperty("id") String id,
        @JsonProperty("version") String version,
        @JsonProperty("technology") String technology,
        @JsonProperty("framework") String framework,
        @JsonProperty("runtime") String runtime,
        @JsonProperty("supported_roles") List<String> supportedRoles,
        @JsonProperty("execution_roles") List<String> executionRoles,
        @JsonProperty("capabilities") List<String> capabilities,
        @JsonProperty("available") boolean available,
        @JsonProperty("availability_reason") String availabilityReason,
        @JsonProperty("language") String language,
        @JsonProperty("display_name") String displayName,
        @JsonProperty("extensions") List<String> extensions,
        @JsonProperty("default_file") String defaultFile,
        @JsonProperty("available_frontend_kinds") List<String> availableFrontendKinds,
        @JsonProperty("evaluation") PracticalTechnologyEvaluationResponse evaluation,
        @JsonProperty("challenge_types") List<PracticalChallengeTypeAvailabilityResponse> challengeTypes) {
}
