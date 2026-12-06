package ar.edu.utn.frc.tup.p4.composition.domain;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Optional;

/**
 * Versioned catalogue of the stacks a component may run as: the legacy console stacks and the planned web
 * stacks (Spring Boot, ASP.NET Core, with optional embedded persistence). It is a server-side contract shared
 * by fixture with Sandbox and Desktop; it is not part of {@code .tpi/composition.json}. A lookup that finds
 * nothing means the combination is unsupported: there is no fallback to a nearby stack.
 *
 * @param contractVersion version of this contract
 * @param stacks every declared stack
 */
@SuppressWarnings("PMD.CommentSize")
public record WebStackContract(@JsonProperty("contract_version") int contractVersion,
        @JsonProperty("stacks") List<Stack> stacks) {

    /** Version this service reads. */
    public static final int VERSION = 1;

    /** Stack that keeps the pre-existing behaviour. */
    public static final String STATUS_LEGACY = "LEGACY";

    /** Stack that is declared but not yet proven end to end. */
    public static final String STATUS_PLANNED = "PLANNED";

    /**
     * Finds the stack of an exact combination.
     * @param technologyId catalog technology id
     * @param framework framework, {@code none} for the legacy console stacks
     * @param persistence embedded persistence, {@code none} when the application keeps no database
     * @return the stack, empty when the combination is not declared
     */
    public Optional<Stack> find(String technologyId, String framework, String persistence) {
        return stacks.stream().filter(stack -> stack.technologyId().equals(technologyId)
                && stack.framework().equals(framework) && stack.persistence().equals(persistence)).findFirst();
    }

    /**
     * One stack.
     * @param id unique id
     * @param technologyId catalog technology id
     * @param framework {@code none}, {@code spring_boot} or {@code aspnet_core}
     * @param persistence {@code none}, {@code jpa_h2} or {@code efcore_sqlite}
     * @param mode {@code CONSOLE} or {@code HTTP_SERVICE}
     * @param projectRoot project folder inside the component root, web stacks only
     * @param internalPort container port of the service, web stacks only
     * @param commands build, test and run argv, web stacks only
     * @param readiness readiness probe, web stacks only
     * @param openapiPath route of the OpenAPI document, web stacks only
     * @param swaggerUiPath route of the interactive UI, web stacks only
     * @param gradingProfile Sandbox grading profile id
     * @param status {@code LEGACY} or {@code PLANNED}
     */
    public record Stack(@JsonProperty("id") String id, @JsonProperty("technology_id") String technologyId,
            @JsonProperty("framework") String framework, @JsonProperty("persistence") String persistence,
            @JsonProperty("mode") String mode, @JsonProperty("project_root") String projectRoot,
            @JsonProperty("internal_port") Integer internalPort, @JsonProperty("commands") Commands commands,
            @JsonProperty("readiness") Readiness readiness, @JsonProperty("openapi_path") String openapiPath,
            @JsonProperty("swagger_ui_path") String swaggerUiPath,
            @JsonProperty("grading_profile") String gradingProfile, @JsonProperty("status") String status) {
    }

    /**
     * Argv of each task; never passed to a shell.
     * @param build build argv
     * @param test test argv
     * @param run run argv
     */
    public record Commands(@JsonProperty("build") List<String> build, @JsonProperty("test") List<String> test,
            @JsonProperty("run") List<String> run) {
    }

    /**
     * Readiness probe of a service.
     * @param kind {@code HTTP}
     * @param path route probed
     * @param timeoutSec seconds to wait
     */
    public record Readiness(@JsonProperty("kind") String kind, @JsonProperty("path") String path,
            @JsonProperty("timeout_sec") Integer timeoutSec) {
    }
}
