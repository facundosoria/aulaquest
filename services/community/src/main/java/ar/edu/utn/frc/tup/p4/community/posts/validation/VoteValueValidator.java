package ar.edu.utn.frc.tup.p4.community.posts.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Validates that the integer vote value is not null and equals either 1 or -1.
 */
// Bean Validation can use the implicit constructor; no instance setup is needed.
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class VoteValueValidator implements ConstraintValidator<ValidVoteValue, Integer> {

    /** Upvote representation constant. */
    public static final int UPVOTE = 1;

    /** Downvote representation constant. */
    public static final int DOWNVOTE = -1;

    /**
     * Checks if the value is non-null and equals 1 or -1.
     *
     * @param value object to validate
     * @param context context in which the constraint is evaluated
     * @return true if value is 1 or -1, false otherwise
     */
    @Override
    public boolean isValid(final Integer value, final ConstraintValidatorContext context) {
        if (value == null) {
            return false;
        }
        return value == UPVOTE || value == DOWNVOTE;
    }
}
