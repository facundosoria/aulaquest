package com.utn.socialnotifications.notifications.category.model;

import java.util.regex.Pattern;

/**
 * Shared limits and formats of the notification category catalog.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CategorySpecs {

    /** Code of the fallback category. It always exists and cannot be disabled or deleted. */
    public static final String OTHER = "OTHER";

    /** Maximum length of a category code. Matches {@code notification_category.code}. */
    public static final int CODE_LENGTH = 50;

    /** Maximum length of a notification type. Matches {@code user_notifications.notification_type}. */
    public static final int TYPE_LENGTH = 50;

    /** Maximum length of the fallback label. */
    public static final int LABEL_LENGTH = 100;

    /** Maximum length of the admin subject id. */
    public static final int ADMIN_ID_LENGTH = 120;

    /** SCREAMING_SNAKE_CASE format shared by category codes and notification types. */
    public static final String CODE_PATTERN = "^[A-Z][A-Z0-9_]{0,49}$";

    /** Compiled {@link #CODE_PATTERN}. */
    private static final Pattern CODE_REGEX = Pattern.compile(CODE_PATTERN);

    private CategorySpecs() {
        // Constants only.
    }

    /**
     * Checks a category code or notification type against {@link #CODE_PATTERN}.
     *
     * @param value value to check.
     * @return {@code true} when the value is SCREAMING_SNAKE_CASE and fits the column.
     */
    public static boolean isValidCode(final String value) {
        return value != null && CODE_REGEX.matcher(value).matches();
    }
}
