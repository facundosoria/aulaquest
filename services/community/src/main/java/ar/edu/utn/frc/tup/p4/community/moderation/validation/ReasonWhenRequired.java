package ar.edu.utn.frc.tup.p4.community.moderation.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Validates that a moderation request carries a reason when its action
 * requires one; the error is reported on the {@code reason} field.
 */
@Documented
@Constraint(validatedBy = ReasonWhenRequiredValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ReasonWhenRequired {

    /**
     * Error message when validation fails.
     *
     * @return validation message
     */
    String message() default "must not be blank";

    /**
     * Selects validation groups.
     *
     * @return applicable groups
     */
    Class<?>[] groups() default { };

    /**
     * Carries validation metadata.
     *
     * @return metadata payloads
     */
    Class<? extends Payload>[] payload() default { };
}
