package ar.edu.utn.frc.tup.p4.community.shared.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Accepts {@code null} and any text without the NUL character.
 */
// Bean Validation can use the implicit constructor; no instance setup is needed.
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class NoNulCharactersValidator implements ConstraintValidator<NoNulCharacters, CharSequence> {

    /** The character PostgreSQL rejects in text values. */
    private static final char NUL = '\u0000';

    /**
     * Checks that the text has no NUL character.
     *
     * @param value text to validate, may be null
     * @param context context in which the constraint is evaluated
     * @return true if the value is null or has no NUL character
     */
    @Override
    public boolean isValid(final CharSequence value, final ConstraintValidatorContext context) {
        return value == null || value.chars().noneMatch(c -> c == NUL);
    }
}
