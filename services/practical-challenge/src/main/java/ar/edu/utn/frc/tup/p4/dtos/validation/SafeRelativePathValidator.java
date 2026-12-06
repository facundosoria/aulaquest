package ar.edu.utn.frc.tup.p4.dtos.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.util.Arrays;
import java.util.regex.Pattern;

/**
 * Validator behind {@link SafeRelativePath}: rejects absolute paths, Windows
 * drive prefixes, leading backslashes, and any {@code ..} path segment.
 */
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class SafeRelativePathValidator implements ConstraintValidator<SafeRelativePath, String> {

    /**
     * Matches a Windows drive prefix, e.g. {@code C:}.
     */
    private static final Pattern WINDOWS_DRIVE_PREFIX = Pattern.compile("^[A-Za-z]:.*");

    /**
     * The segment that denotes a parent directory.
     */
    private static final String PARENT_SEGMENT = "..";

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.isBlank()) {
            return true;
        }
        if (value.startsWith("/") || value.startsWith("\\") || WINDOWS_DRIVE_PREFIX.matcher(value).matches()) {
            return false;
        }
        String normalized = value.replace('\\', '/');
        return Arrays.stream(normalized.split("/")).noneMatch(PARENT_SEGMENT::equals);
    }
}
