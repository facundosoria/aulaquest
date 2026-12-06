package ar.edu.utn.frc.tup.p4.community.posts.validation;

import ar.edu.utn.frc.tup.p4.community.forums.domain.TagNormalizer;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/** Rejects tag input that cannot fit the canonical PostgreSQL tag columns. */
// Bean Validation can use the implicit constructor; no instance setup is needed.
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class TagNameValidator implements ConstraintValidator<ValidTagName, String> {

    /** PostgreSQL VARCHAR length, measured in Unicode code points. */
    private static final int MAX_LENGTH = 50;

    @Override
    public boolean isValid(final String value, final ConstraintValidatorContext context) {
        if (value == null || value.indexOf('\0') >= 0 || value.codePointCount(0, value.length()) > MAX_LENGTH) {
            return false;
        }
        try {
            final String normalized = TagNormalizer.normalize(value);
            return normalized.codePointCount(0, normalized.length()) <= MAX_LENGTH;
        } catch (IllegalArgumentException error) {
            return false;
        }
    }
}
