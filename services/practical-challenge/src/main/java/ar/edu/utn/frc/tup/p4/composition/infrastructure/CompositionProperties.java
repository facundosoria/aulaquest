package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * Composition execution budget from {@code app.composition}.
 *
 * <p>No approved aggregate CPU, memory and process policy per session exists yet (neither Desktop nor Sandbox
 * defines a component count), so the budget is an explicit deployment setting with no value in code: it is
 * required and at least one, and a missing or invalid value stops the application at startup instead of
 * silently applying an invented number. {@code application.yml} carries the operated value.
 */
@SuppressWarnings("PMD.CommentSize")
@Data
@Component
@Validated
@ConfigurationProperties(prefix = "app.composition")
public class CompositionProperties {

    /** Most component instances one composition may run; required, never defaulted in code. */
    @NotNull
    @Min(1)
    private Integer maxComponents;

    /** Most HTTP services one composition may run; stays at one until grading several of them is proven. */
    @NotNull
    @Min(1)
    private Integer maxHttpServices = CompositionLimits.DEFAULT_MAX_HTTP_SERVICES;

    /** Most components one evaluation may select; the Sandbox's {@code sandbox.composition.max-graded-components}. */
    @NotNull
    @Min(1)
    private Integer maxSelectedComponents = CompositionLimits.DEFAULT_MAX_SELECTED_COMPONENTS;

    /**
     * The limits the validator applies.
     * @return the configured budget
     * @throws IllegalStateException when the budget is not configured
     * @throws IllegalArgumentException when the configured budget is below one
     */
    public CompositionLimits limits() {
        if (maxComponents == null) {
            throw new IllegalStateException("app.composition.max-components is not configured");
        }
        return new CompositionLimits(maxComponents, maxHttpServices, maxSelectedComponents);
    }
}
