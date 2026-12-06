package ar.edu.utn.frc.tup.p4.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Field-level constraint validating that a {@link java.math.BigDecimal} coin
 * amount is a whole number of coins with at most {@link #integer()} digits.
 * Unlike {@code @Digits(fraction = 0)}, trailing zero decimals such as
 * {@code 200.00} are accepted, because they are still whole coins.
 * {@code null} is valid; combine with {@code @NotNull} when required.
 */
@Documented
@Constraint(validatedBy = WholeCoinsValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface WholeCoins {

    /**
     * Violation message.
     *
     * @return message template
     */
    String message() default "El monto debe ser un número entero de monedas";

    /**
     * Maximum number of integer digits allowed.
     *
     * @return maximum integer digits
     */
    int integer();

    /**
     * Validation groups.
     *
     * @return group classes
     */
    Class<?>[] groups() default {};

    /**
     * Payload classes for extensibility.
     *
     * @return payload classes
     */
    Class<? extends Payload>[] payload() default {};
}
