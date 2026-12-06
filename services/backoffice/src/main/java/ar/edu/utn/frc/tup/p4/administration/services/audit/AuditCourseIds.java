package ar.edu.utn.frc.tup.p4.administration.services.audit;

import java.util.UUID;
import java.util.regex.Pattern;

/** Converts optional reporting course text without inventing UUID identities. */
public final class AuditCourseIds {

    /** Canonical UUID shape; UUID.fromString also accepts abbreviated groups. */
    private static final Pattern UUID_FORMAT = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /** Prevents instantiation of the shared parser. */
    private AuditCourseIds() {
    }

    /** Parses canonical UUID text; keep other course text in the snapshot.
     * @param courseId nullable, unmodified reporting identifier
     * @return UUID or null for missing, blank or non-UUID text
     */
    public static UUID parseOrNull(String courseId) {
        if (courseId == null || !UUID_FORMAT.matcher(courseId).matches()) {
            return null;
        }
        return UUID.fromString(courseId);
    }
}
