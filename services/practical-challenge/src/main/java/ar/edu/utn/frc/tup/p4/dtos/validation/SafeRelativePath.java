package ar.edu.utn.frc.tup.p4.dtos.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Validates that a string is a safe relative file path: no absolute path,
 * no drive prefix, and no {@code ..} segment able to escape the directory
 * it is resolved against. A blank value is considered valid; pair this
 * constraint with {@code @NotBlank} where the path is required.
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = SafeRelativePathValidator.class)
public @interface SafeRelativePath {

    /**
     * Validation failure message.
     * @return the message
     */
    String message() default "The file path must be a safe relative path";

    /**
     * Validation groups.
     * @return the groups
     */
    Class<?>[] groups() default {};

    /**
     * Validation payload.
     * @return the payload
     */
    Class<? extends Payload>[] payload() default {};
}
