package ar.edu.utn.frc.tup.p4.assessment.observability;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.Name;
import org.springframework.boot.convert.DurationStyle;

/**
 * Collector settings. Overdue is diagnostic, not a retry eligibility window.
 * @param populationInterval delay between population refreshes
 * @param dispatchOverdueAfter age at which a valid pending dispatch is overdue
 */
@ConfigurationProperties("app.assessment.observability")
public record AssessmentPopulationProperties(
        Duration populationInterval, Duration dispatchOverdueAfter) {
    /** Validate durations before scheduling starts. */
    public AssessmentPopulationProperties {
        requirePositive(populationInterval, "population-interval");
        requirePositive(dispatchOverdueAfter, "dispatch-overdue-after");
    }

    /**
     * Binds raw text so an explicit empty setting cannot silently use a default.
     * @param populationIntervalValue configured collector interval
     * @param dispatchOverdueAfterValue configured observation threshold
     */
    @ConstructorBinding
    public AssessmentPopulationProperties(
            @Name("population-interval") @DefaultValue("PT10S") String populationIntervalValue,
            @Name("dispatch-overdue-after") @DefaultValue("PT10M") String dispatchOverdueAfterValue) {
        this(parse(populationIntervalValue, "population-interval"),
                parse(dispatchOverdueAfterValue, "dispatch-overdue-after"));
    }

    private static Duration parse(String value, String name) {
        try {
            return DurationStyle.detectAndParse(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("app.assessment.observability." + name + " must be a duration", invalid);
        }
    }

    private static void requirePositive(Duration duration, String name) {
        if (duration == null || duration.isNegative() || duration.isZero() || duration.toMillis() < 1) {
            throw new IllegalArgumentException("app.assessment.observability." + name + " must be at least 1 ms");
        }
    }
}
