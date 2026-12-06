package ar.edu.utn.frc.tup.p4.llm.authoring;

import java.util.UUID;

/**
 * Validated terminal status of an authoring request, as announced by the LLM service.
 *
 * @param eventId unique event identifier
 * @param organizationId organization that owns the request
 * @param requestId durable LLM request id
 * @param courseCohortId cohort that owns the request
 * @param challengeId challenge the request applies to
 * @param status remote status, {@code READY} or {@code FAILED}
 * @param failureCode safe failure code, only when {@code FAILED}
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record AuthoringStatusEvent(UUID eventId, UUID organizationId, UUID requestId, UUID courseCohortId,
                                   UUID challengeId, String status, String failureCode) {
}
