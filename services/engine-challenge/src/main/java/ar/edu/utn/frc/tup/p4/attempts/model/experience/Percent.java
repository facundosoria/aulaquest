package ar.edu.utn.frc.tup.p4.attempts.model.experience;

import java.math.BigDecimal;
import java.util.Objects;

/** A percentage on the 0 to 100 scale.
 * @param value percentage amount
 */
public record Percent(BigDecimal value) {

    /** Top of the percentage scale. */
    private static final BigDecimal TOP = BigDecimal.valueOf(100);

    /** Zero percent. */
    public static final Percent ZERO = new Percent(BigDecimal.ZERO);

    /** One hundred percent. */
    public static final Percent HUNDRED = new Percent(TOP);

    /** Rejects a percentage outside the scale. */
    public Percent {
        Objects.requireNonNull(value, "value");
        if (value.compareTo(BigDecimal.ZERO) < 0 || value.compareTo(TOP) > 0) {
            throw new IllegalArgumentException("Percent must be between 0 and 100, came " + value);
        }
    }

    /** Builds a validated percentage.
     * @param value percentage on the 0 to 100 scale
     * @return the validated percentage
     */
    public static Percent of(BigDecimal value) {
        return new Percent(value);
    }

    /** Truncates any amount to the scale, keeping its numeric value.
     * @param value amount to clamp, never null
     * @return the amount inside the 0 to 100 scale
     */
    public static Percent clamped(BigDecimal value) {
        Objects.requireNonNull(value, "value");
        return new Percent(value.min(TOP).max(BigDecimal.ZERO));
    }

    /** Whether this is the top of the scale.
     * @return true when the value is exactly 100
     */
    public boolean isTop() {
        return value.compareTo(TOP) == 0;
    }
}
