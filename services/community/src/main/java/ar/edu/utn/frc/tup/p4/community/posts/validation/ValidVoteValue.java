package ar.edu.utn.frc.tup.p4.community.posts.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Validates that a vote value is strictly 1 (upvote) or -1 (downvote).
 */
@Documented
@Constraint(validatedBy = VoteValueValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidVoteValue {

    /**
     * Error message when validation fails.
     *
     * @return validation message
     */
    String message() default "must be either 1 or -1";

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
