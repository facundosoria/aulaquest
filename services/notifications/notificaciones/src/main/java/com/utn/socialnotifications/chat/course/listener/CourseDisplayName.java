package com.utn.socialnotifications.chat.course.listener;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Reads the visible course name from a courses event.
 */
public final class CourseDisplayName {

    /** Payload fields that may carry the visible course name. */
    private static final String[] FIELDS = {
        "display_name", "course_name", "subject_name", "name", "materia"
    };

    private CourseDisplayName() {
        // Utility.
    }

    /**
     * Reads the name.
     *
     * @param body event body.
     * @return trimmed name, or null when the event did not carry one.
     */
    public static String read(final JsonNode body) {
        if (body == null) {
            return null;
        }
        for (final String field : FIELDS) {
            final JsonNode node = body.get(field);
            if (node != null && !node.isNull() && !node.asText().isBlank()) {
                return node.asText().trim();
            }
        }
        return null;
    }
}
