package ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/**
 * Known Roadmap ineligibility reasons.
 * Eligibility decisions retain the raw reason string.
 */
public enum RoadmapIneligibilityReason {

    /** Student is not enrolled in the course. */
    NOT_ENROLLED("not_enrolled"),

    /** Course has been archived. */
    COURSE_ARCHIVED("course_archived"),

    /** Required learning content has not been read. */
    CONTENT_NOT_READ("content_not_read"),

    /** Prerequisites for this node are pending completion. */
    PREREQUISITE_PENDING("prerequisite_pending"),

    /** Student does not belong to a group allowed to access the node. */
    GROUP_RESTRICTED("group_restricted"),

    /** Node access is restricted by its availability dates. */
    DATE_RESTRICTED("date_restricted"),

    /** Student has no lives remaining. */
    NO_LIVES("no_lives"),

    /** Prerequisites between units are pending completion. */
    UNIT_PREREQUISITE_PENDING("unit_prerequisite_pending"),

    /**
     * An upstream Roadmap dependency (Accounting or Courses) did not respond
     * or returned invalid data.
     */
    ORIGIN_UNAVAILABLE("origin_unavailable"),

    /**
     * Challenge linked to the node has been archived or is unavailable.
     */
    CHALLENGE_UNAVAILABLE("challenge_unavailable"),

    /** Historical recovery reason retained for compatibility.
     * @deprecated Retired from the active Roadmap gate vocabulary.
     */
    @Deprecated
    RECOVERY_PENDING("recovery_pending");

    /** Wire value in the JSON payload. */
    private final String value;

    RoadmapIneligibilityReason(String serializedValue) {
        this.value = serializedValue;
    }

    /**
     * Serialized json value.
     *
     * @return code as string
     */
    @JsonValue
    public String getValue() {
        return value;
    }

    /**
     * Parses a wire string into an ineligibility reason.
     *
     * @param text input wire code
     * @return matching reason, or null if null or unrecognized
     */
    @JsonCreator
    public static RoadmapIneligibilityReason fromString(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String normalized = text.trim().toLowerCase(Locale.ROOT);
        for (RoadmapIneligibilityReason reason : values()) {
            if (reason.value.equalsIgnoreCase(normalized) || reason.name().equalsIgnoreCase(normalized)) {
                return reason;
            }
        }
        return null;
    }
}
