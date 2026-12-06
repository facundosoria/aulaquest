package ar.edu.utn.frc.tup.p4.composition.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * What a composition v2 document may use in this deployment. A capability is available only when its
 * technology is configured here and its mode is verified to run; nothing else may be advertised.
 * @param catalogVersion version of the technology catalog
 * @param documentVersion version of the composition document this service validates
 * @param maxComponents configured execution budget, most components per composition
 * @param maxHttpServices configured limit of HTTP services, the most one composition may run at once
 * @param publication whether a v2 composition can be published; it cannot until the shared contract is agreed
 * @param capabilities every technology, function and mode, available or not, with the reason
 * @param webStacks planned full-stack web stacks with their availability; absent from the wire when empty
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record CompositionCapabilitiesResponse(
        @JsonProperty("catalog_version") int catalogVersion,
        @JsonProperty("document_version") int documentVersion,
        @JsonProperty("max_components") int maxComponents,
        @JsonProperty("max_http_services") int maxHttpServices,
        @JsonProperty("publication") String publication,
        @JsonProperty("capabilities") List<Capability> capabilities,
        @JsonProperty("web_stacks") @JsonInclude(JsonInclude.Include.NON_EMPTY) List<WebStack> webStacks) {

    /**
     * One technology, function and mode.
     * @param technologyId catalog id
     * @param function BACKEND or FRONTEND
     * @param mode HTTP_SERVICE, CONSOLE or BROWSER_DEV_SERVER
     * @param runtimeRef approved runtime the server resolves
     * @param available whether a component may use it now
     * @param unavailableReason why not, absent when available
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Capability(
            @JsonProperty("technology_id") String technologyId,
            @JsonProperty("function") String function,
            @JsonProperty("mode") String mode,
            @JsonProperty("runtime_ref") String runtimeRef,
            @JsonProperty("available") boolean available,
            @JsonProperty("unavailable_reason") String unavailableReason) {
    }

    /**
     * One planned web stack and whether this deployment can run it.
     * @param stackId id in the stack contract, absent for an unknown combination
     * @param technologyId catalog id of the technology
     * @param framework framework of the stack
     * @param persistence embedded persistence of the stack
     * @param mode execution mode, HTTP_SERVICE for a web stack
     * @param available whether a component may use it now
     * @param unavailableReason stable code and detail, absent when available
     * @param unsupportedChallengeTypes names of the supported challenge types this stack does not admit, judged by
     *        the rules challenge creation applies; always present, empty when every type admits the stack, so a
     *        client can tell a backend that reports it from one that does not
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public record WebStack(
            @JsonProperty("stack_id") String stackId,
            @JsonProperty("technology_id") String technologyId,
            @JsonProperty("framework") String framework,
            @JsonProperty("persistence") String persistence,
            @JsonProperty("mode") String mode,
            @JsonProperty("available") boolean available,
            @JsonProperty("unavailable_reason") String unavailableReason,
            @JsonProperty("unsupported_challenge_types") List<String> unsupportedChallengeTypes) {

        /**
         * The same stack reporting the challenge types it does not admit.
         * @param unsupported names of the unsupported challenge types
         * @return the copy
         */
        public WebStack withUnsupportedChallengeTypes(List<String> unsupported) {
            return new WebStack(stackId, technologyId, framework, persistence, mode, available, unavailableReason,
                    unsupported);
        }
    }
}
