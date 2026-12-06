package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

/**
 * A flag of CON-501, in its fixed shape.
 *
 * @param code the flag code, {@link FlagCode#name()} or a literal received
 * @param severity the severity, always {@code REVIEW}
 * @param category how the flag is presented: a behavior signal, an evidence-integrity notice or a technical note
 * @param evidenceEventIds the events the flag refers to
 * @param detail the code-specific detail
 */
@SuppressWarnings("PMD.CommentSize")
public record TimelineFlag(String code, String severity, String category, List<UUID> evidenceEventIds, JsonNode detail) {

    /** The only severity CON-501 defines; TML-020 forbids automating verdicts. */
    public static final String SEVERITY_REVIEW = "REVIEW";

    /**
     * Builds a REVIEW flag for a known code.
     * @param code the flag code
     * @param evidenceEventIds the events the flag refers to
     * @param detail the code-specific detail
     * @return the flag
     */
    public static TimelineFlag of(FlagCode code, List<UUID> evidenceEventIds, JsonNode detail) {
        return new TimelineFlag(code.name(), SEVERITY_REVIEW, code.category().name(), List.copyOf(evidenceEventIds), detail);
    }
}
