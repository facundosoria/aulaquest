package ar.edu.utn.frc.tup.p4.platform.stubs;

import ar.edu.utn.frc.tup.p4.shared.integration.administration.ParameterCatalog;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseCohortResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseParameterResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseConfigurationResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Development-only Courses global and effective parameter responses. */
@RestController
@Profile("dev & !prod")
@ConditionalOnProperty(name = "challenge.stubs.enabled", havingValue = "true")
public class CourseParametersStubController {

    /** Delay used to exercise the parameter client timeout. */
    private static final long DELAY_MILLIS = 3000L;
    /** Response mode that exercises the timeout. */
    private static final String DELAY_MODE = "DELAY";
    /** Fixture XP for easy challenges. */
    private static final int EASY_XP = 100;
    /** Fixture XP for medium challenges. */
    private static final int MEDIUM_XP = 250;
    /** Fixture XP for hard challenges. */
    private static final int HARD_XP = 500;
    /** Fixture XP for low LLM complexity. */
    private static final int LOW_COMPLEXITY_XP = 10;
    /** Fixture XP for medium LLM complexity. */
    private static final int MEDIUM_COMPLEXITY_XP = 20;
    /** Fixture XP for high LLM complexity. */
    private static final int HIGH_COMPLEXITY_XP = 30;
    /** Fixture coins for mandatory challenges. */
    private static final int MANDATORY_COINS = 100;
    /** Fixture coins for optional challenges. */
    private static final int OPTIONAL_COINS = 50;
    /** Fixture quality adjustment percentage. */
    private static final int QUALITY_PERCENT = 15;
    /** Fixture AI adjustment percentage. */
    private static final int AI_PERCENT = 20;
    /** Fixture cohort retry ceiling. */
    private static final int RETRY_CEILING = 3;
    /** Cohort that serves a visible PAR-13 override for local verification. */
    public static final UUID OVERRIDE_COHORT =
            UUID.fromString("00000000-0000-0000-0000-000000000002");
    /** Cohort without AI enabled for local verification. */
    public static final UUID NO_AI_COHORT =
            UUID.fromString("00000000-0000-0000-0000-000000000003");
    /** Overridden retry ceiling. */
    private static final int OVERRIDE_RETRY_CEILING = 1;
    /** Overridden cohort configuration revision. */
    private static final long OVERRIDE_REVISION = 1L;

    /** Reads the global authoring catalog.
     * @param mode optional partial response or delay simulation
     * @return versioned global parameters
     */
    @GetMapping("/stubs/course/parameters")
    public List<CourseParameterResponse> parameters(
            @RequestParam(name = "mode", defaultValue = "OK") String mode) {
        String normalized = mode.toUpperCase(Locale.ROOT);
        if (DELAY_MODE.equals(normalized)) {
            delay();
        }
        List<CourseParameterResponse> catalog = List.of(
                new CourseParameterResponse("PAR-01",
                        Map.of("easy", EASY_XP, "medium", MEDIUM_XP, "hard", HARD_XP), 1),
                new CourseParameterResponse("PAR-02",
                        Map.of("low", LOW_COMPLEXITY_XP, "medium", MEDIUM_COMPLEXITY_XP,
                                "high", HIGH_COMPLEXITY_XP), 1),
                new CourseParameterResponse("PAR-03",
                        Map.of("mandatory", MANDATORY_COINS, "optional", OPTIONAL_COINS), 1),
                new CourseParameterResponse("PAR-04", QUALITY_PERCENT, 1),
                new CourseParameterResponse("PAR-05", AI_PERCENT, 1),
                new CourseParameterResponse("PAR-13", RETRY_CEILING, 1));
        return "PARTIAL".equals(normalized) ? catalog.subList(0, catalog.size() - 1) : catalog;
    }

    /** Reads the complete effective cohort configuration.
     * @param courseCohortId cohort identity
     * @param mode optional response simulation
     * @return effective values and cohort revision
     */
    @GetMapping("/stubs/course/course-cohorts/{courseCohortId}/configuration")
    public CourseConfigurationResponse configuration(
            @PathVariable UUID courseCohortId,
            @RequestParam(name = "mode", defaultValue = "OK") String mode) {
        boolean overridden = OVERRIDE_COHORT.equals(courseCohortId);
        Map<String, CourseConfigurationResponse.ParameterValue> values = parameters(mode).stream()
                .collect(Collectors.toMap(CourseParameterResponse::key,
                        parameter -> new CourseConfigurationResponse.ParameterValue(
                                overridden && CourseParameters.PAR_13.equals(parameter.key())
                                        ? OVERRIDE_RETRY_CEILING : parameter.value(),
                                parameter.version()), (first, second) -> first, HashMap::new));
        // Retry XP penalty keys with their catalog defaults, except enabled:
        // the stub models a course that opted out, so local development
        // keeps today's awards.
        values.put(ParameterCatalog.XP_PENALTY_ENABLED_KEY, new CourseConfigurationResponse.ParameterValue(false, 1));
        values.put(ParameterCatalog.XP_PENALTY_PER_RETRY_KEY, new CourseConfigurationResponse.ParameterValue(
                ParameterCatalog.XP_PENALTY_PER_RETRY_DEFAULT, 1));
        values.put(ParameterCatalog.XP_PENALTY_PER_LIFE_LOST_KEY, new CourseConfigurationResponse.ParameterValue(
                ParameterCatalog.XP_PENALTY_PER_LIFE_LOST_DEFAULT, 1));
        values.put(ParameterCatalog.XP_PENALTY_PER_RECOVERY_KEY, new CourseConfigurationResponse.ParameterValue(
                ParameterCatalog.XP_PENALTY_PER_RECOVERY_DEFAULT, 1));
        values.put(ParameterCatalog.XP_PENALTY_MAX_KEY, new CourseConfigurationResponse.ParameterValue(
                ParameterCatalog.XP_PENALTY_MAX_DEFAULT, 1));
        return new CourseConfigurationResponse(courseCohortId, overridden ? OVERRIDE_REVISION : 0L, values);
    }

    /** Reads the cohort AI enablement state.
     * @param courseCohortId cohort identity
     * @param mode optional response simulation
     * @return cohort response with AI status
     */
    @GetMapping("/stubs/course/course-cohorts/{courseCohortId}")
    public CourseCohortResponse cohort(
            @PathVariable UUID courseCohortId,
            @RequestParam(name = "mode", defaultValue = "OK") String mode) {
        String normalized = mode.toUpperCase(Locale.ROOT);
        if (DELAY_MODE.equals(normalized)) {
            delay();
        }
        boolean ai = !NO_AI_COHORT.equals(courseCohortId) && !"NO_AI".equals(normalized);
        return new CourseCohortResponse(courseCohortId, ai);
    }

    private void delay() {
        try {
            Thread.sleep(DELAY_MILLIS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
