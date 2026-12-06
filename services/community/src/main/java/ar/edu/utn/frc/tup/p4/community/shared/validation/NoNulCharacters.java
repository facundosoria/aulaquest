package ar.edu.utn.frc.tup.p4.community.shared.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Rejects text with the NUL character, which PostgreSQL rejects in TEXT.
 * A {@code null} value is valid; use {@code @NotBlank} to require a value.
 */
@Documented
@Constraint(validatedBy = NoNulCharactersValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT,
        ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
public @interface NoNulCharacters {

    /**
     * Error message when validation fails.
     *
     * @return validation message
     */
    String message() default "must not contain NUL characters";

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
