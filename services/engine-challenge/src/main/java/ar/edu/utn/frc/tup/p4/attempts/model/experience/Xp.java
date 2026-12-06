package ar.edu.utn.frc.tup.p4.attempts.model.experience;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/** Whole experience points; a negative amount removes experience.
 * @param points whole points
 */
public record Xp(int points) {

    /** No experience. */
    public static final Xp ZERO = new Xp(0);

    /** Rounds an exact amount to whole points with the award HALF_UP rule.
     * @param value amount to round, never null
     * @return the rounded points
     */
    public static Xp rounded(BigDecimal value) {
        Objects.requireNonNull(value, "value");
        return new Xp(value.setScale(0, RoundingMode.HALF_UP).intValueExact());
    }

    /** Builds a whole amount.
     * @param points whole points, negative for a removal
     * @return the amount
     */
    public static Xp of(int points) {
        return new Xp(points);
    }

    /** Adds another amount.
     * @param other amount to add, never null
     * @return the sum
     */
    public Xp plus(Xp other) {
        Objects.requireNonNull(other, "other");
        return new Xp(points + other.points);
    }

    /** Subtracts another amount.
     * @param other amount to remove, never null
     * @return the difference
     */
    public Xp minus(Xp other) {
        Objects.requireNonNull(other, "other");
        return new Xp(points - other.points);
    }

    /** Keeps this amount under a bound.
     * @param maximum upper bound, never null
     * @return this amount, or the bound when it is smaller
     */
    public Xp atMost(Xp maximum) {
        Objects.requireNonNull(maximum, "maximum");
        return points <= maximum.points ? this : maximum;
    }
}
