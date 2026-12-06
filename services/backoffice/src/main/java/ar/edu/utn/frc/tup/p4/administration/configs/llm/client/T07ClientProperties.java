package ar.edu.utn.frc.tup.p4.administration.configs.llm.client;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the HTTP client to llm-service (T07) admin endpoints
 * (app.integration.t07, task 04-T1). Off by default: the stubs answer.
 */
@Getter
@Setter
@NoArgsConstructor
@Validated
@ConfigurationProperties(prefix = "app.integration.t07")
public class T07ClientProperties {

    /** Default connect and read timeout, in ms (Skill Hub: 3 s). */
    private static final long DEFAULT_TIMEOUT_MS = 3_000L;

    /** Default attempts of a read: the first one plus one retry. */
    private static final int DEFAULT_MAX_READ_ATTEMPTS = 2;

    /** Default pause between read attempts, in ms. */
    private static final long DEFAULT_RETRY_BACKOFF_MS = 200L;

    /** Whether the real client replaces the stubs. */
    private boolean enabled;

    /** Whether Users signs an optional delegated-actor claim. */
    private boolean onBehalfOfEnabled;

    /** llm-service base path behind the Gateway (/admin, /courses). */
    @NotBlank
    private String basePath = "/api/llm";

    /** Audience of the service token: the Eureka id of llm-service. */
    @NotBlank
    private String audience = "llm-service";

    /** Scopes of the service token, one per T07 route group (C1, agreed on 2026-10-06). */
    @Valid
    @NotNull
    private Scopes scopes = new Scopes();

    /** Connect timeout, in ms. */
    @Positive
    private long connectTimeoutMs = DEFAULT_TIMEOUT_MS;

    /** Read timeout, in ms. */
    @Positive
    private long readTimeoutMs = DEFAULT_TIMEOUT_MS;

    /** Total attempts of a GET, the first one included. */
    @Min(1)
    private int maxReadAttempts = DEFAULT_MAX_READ_ATTEMPTS;

    /** Pause between read attempts, in ms. */
    @Min(0)
    private long retryBackoffMs = DEFAULT_RETRY_BACKOFF_MS;

    /**
     * Scope of each T07 route group, as llm-service checks them in its
     * application.yml (C1). A token is requested and cached per scope.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class Scopes {

        /** Provider credentials, evaluator models, adapters and course calibrations. */
        @NotBlank
        private String goldenSet = "llm.golden-set.manage";

        /** Institutional calibration (/admin/institutional-calibration). */
        @NotBlank
        private String institutionalCalibration = "llm.institutional-calibration.manage";

        /** Model assignments per AI function (/model-assignments). */
        @NotBlank
        private String modelAssignment = "llm.model-assignment.manage";

        /** Institutional rubric templates (/admin/rubric-templates). */
        @NotBlank
        private String rubricTemplate = "llm.rubric-template.manage";
    }
}
