package ar.edu.utn.frc.tup.p4.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Class-level constraint validating that a publish request's {@code configuration}
 * carries every field required by its {@code itemType}, per the entity's own
 * required-field map (SHIELD, BOOST_XP/BOOST_COINS, LIFE).
 */
@Documented
@Constraint(validatedBy = ValidOfferConfigurationValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidOfferConfiguration {

    /**
     * Default violation message template, overridden per-field by the validator.
     *
     * @return message template
     */
    String message() default "La configuración no incluye todos los campos requeridos para el tipo de ítem seleccionado";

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
