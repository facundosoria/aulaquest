package ar.edu.utn.frc.tup.p4.reporting.services.courseconfig.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.CohortLivesConfigDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.LivesConfigSource;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

/**
 * Reads a PAR-12 value: initial_lives and max_lives (0..int bound).
 * Accepts historical cohort values > 10 for read/reporting parity.
 */
final class LivesConfigValues {

    /** Key of the lives capacity parameter. */
    static final String LIVES_PARAMETER_KEY = "PAR-12";

    /** Field with the lives a student starts with. */
    static final String INITIAL_LIVES = "initial_lives";

    /** Field with the upper bound of the lives. */
    static final String MAX_LIVES = "max_lives";

    /** Upper bound for lives in read path; preserves historical overrides. */
    private static final BigDecimal MAX_LIVES_VALUE = BigDecimal.valueOf(Integer.MAX_VALUE);

    /** Static helpers only: it must not be instantiated. */
    private LivesConfigValues() {
    }

    /**
     * Turns a PAR-12 value into the lives capacity, when it is valid.
     *
     * @param value free JSON value, e.g. {"initial_lives": 3, "max_lives": 3}
     * @param source where the value was read from
     * @return the capacity, or empty when the value breaks the PAR-12 rule
     */
    static Optional<CohortLivesConfigDto> parse(Object value, LivesConfigSource source) {
        if (!(value instanceof Map<?, ?> fields)) {
            return Optional.empty();
        }
        Optional<Integer> initial = wholeLives(fields.get(INITIAL_LIVES));
        Optional<Integer> max = wholeLives(fields.get(MAX_LIVES));
        if (initial.isEmpty() || max.isEmpty() || initial.get() > max.get()) {
            return Optional.empty();
        }
        return Optional.of(CohortLivesConfigDto.builder()
                .initialLives(initial.get())
                .maxLives(max.get())
                .source(source)
                .build());
    }

    /**
     * Reads one lives field: a number with no decimals (3.0 counts as 3).
     *
     * @param field the JSON value of the field, null when it is missing
     * @return the lives, or empty when not a whole number from 0 to the int bound
     */
    private static Optional<Integer> wholeLives(Object field) {
        if (!(field instanceof Number number)) {
            return Optional.empty();
        }
        BigDecimal lives;
        try {
            lives = new BigDecimal(number.toString());
        } catch (NumberFormatException notFinite) {
            return Optional.empty();
        }
        if (lives.signum() < 0 || lives.compareTo(MAX_LIVES_VALUE) > 0 || lives.stripTrailingZeros().scale() > 0) {
            return Optional.empty();
        }
        return Optional.of(lives.intValueExact());
    }
}
