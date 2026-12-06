package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * Request to start or resume an attempt for the authenticated student.
 *
 * <p>Catalogo agnostico (G09-HU39): Roadmap owns the curricular context and
 * reports it through the eligibility gate. This flag is accepted on the wire
 * for compatibility but never trusted: the service always uses the gate value.
 *
 * @param courseId course context identifier
 * @param nodeId roadmap node identifier
 * @param attemptType business attempt type (NORMAL, LIVES, LLM, EXAM). Required on the wire, but
 *     used only when the Roadmap eligibility gate reports no type of its own: the gate decides
 *     (issue #323) and a student-supplied value never overrides it
 * @param isMandatory deprecated compatibility field: Roadmap now governs obligatoriness through the
 *     eligibility gate, so student-supplied values are ignored; it will be removed in the next API revision
 * @param useItems {@code false} to start without items, so Accounting reserves none (issue #407);
 *     absent or {@code true} reserves the equipped items the challenge allows, as before. It only
 *     applies to a new attempt: resuming one keeps the choice it was opened with
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptStartRequest(
        @NotNull
        @JsonProperty("course_id")
        UUID courseId,

        @NotNull
        @JsonProperty("node_id")
        UUID nodeId,

        @NotNull
        @JsonProperty("attempt_type")
        AttemptType attemptType,

        @Deprecated
        @JsonProperty("is_mandatory")
        Boolean isMandatory,

        @JsonProperty("use_items")
        Boolean useItems) {

    /**
     * Creates a request without the deprecated client-supplied mandatory hint.
     *
     * @param courseIdValue course context identifier
     * @param nodeIdValue roadmap node identifier
     * @param attemptTypeValue business attempt type (NORMAL, LIVES, LLM, EXAM)
     */
    public AttemptStartRequest(UUID courseIdValue, UUID nodeIdValue, AttemptType attemptTypeValue) {
        this(courseIdValue, nodeIdValue, attemptTypeValue, null, null);
    }

    /**
     * Creates a request that keeps the default item choice.
     *
     * @param courseIdValue course context identifier
     * @param nodeIdValue roadmap node identifier
     * @param attemptTypeValue business attempt type (NORMAL, LIVES, LLM, EXAM)
     * @param isMandatoryValue deprecated client-supplied mandatory hint, ignored
     */
    public AttemptStartRequest(UUID courseIdValue, UUID nodeIdValue, AttemptType attemptTypeValue,
            Boolean isMandatoryValue) {
        this(courseIdValue, nodeIdValue, attemptTypeValue, isMandatoryValue, null);
    }

    /**
     * Whether the student asked to start without items.
     *
     * @return true only when {@code use_items} is explicitly false
     */
    public boolean declinesItems() {
        return Boolean.FALSE.equals(useItems);
    }
}
