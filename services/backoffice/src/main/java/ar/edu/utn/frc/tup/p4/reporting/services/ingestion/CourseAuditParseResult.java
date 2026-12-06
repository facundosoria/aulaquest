package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import lombok.Value;

/** Outcome of reading a course governance envelope without side effects. */
@Value
public class CourseAuditParseResult {

    /** Whether the envelope was supported and well formed. */
    private final Outcome outcome;

    /** Parsed facts, only for a parsed outcome. */
    private final CourseAuditEvent event;

    /** Safe rejection reason, only for an invalid outcome. */
    private final String reason;

    /** What an incoming course event can be. */
    public enum Outcome {
        /** A supported governance event with usable facts. */
        PARSED,
        /** An unrelated event, which is not an error. */
        UNSUPPORTED,
        /** A malformed supported event or envelope. */
        INVALID
    }

    /**
     * Accepts the facts of a supported event.
     * @param parsedEvent validated facts
     * @return successful result
     */
    public static CourseAuditParseResult parsed(CourseAuditEvent parsedEvent) {
        return new CourseAuditParseResult(Outcome.PARSED, parsedEvent, null);
    }

    /**
     * Skips an event outside the audit scope.
     * @return non-error result without facts
     */
    public static CourseAuditParseResult unsupported() {
        return new CourseAuditParseResult(Outcome.UNSUPPORTED, null, null);
    }

    /**
     * Rejects malformed input without exposing its values.
     * @param diagnostic field-level rejection reason
     * @return invalid result without partial facts
     */
    public static CourseAuditParseResult invalid(String diagnostic) {
        return new CourseAuditParseResult(Outcome.INVALID, null, diagnostic);
    }
}
