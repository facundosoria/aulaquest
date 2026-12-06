package ar.edu.utn.frc.tup.p4.community.posts.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Validates one tag using the persistence normalization and length rules. */
@Documented
@Constraint(validatedBy = TagNameValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidTagName {

    /**
     * Describes invalid tag input.
     * @return validation message
     */
    String message() default "must be nonblank and at most 50 characters before and after normalization";

    /**
     * Selects validation groups.
     * @return applicable groups
     */
    Class<?>[] groups() default { };

    /**
     * Carries validation metadata.
     * @return metadata payloads
     */
    Class<? extends Payload>[] payload() default { };
}
