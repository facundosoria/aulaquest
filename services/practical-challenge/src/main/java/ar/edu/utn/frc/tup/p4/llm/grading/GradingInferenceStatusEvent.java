package ar.edu.utn.frc.tup.p4.llm.grading;

import java.util.UUID;

/**
 * Terminal status of a grading inference announced on {@code llm.events}.
 * It is only a hint: the outcome is always read with the lookup (GET).
 * @param eventId unique event identifier
 * @param inferenceId identity the call travelled under on the wire
 * @param status {@code COMPLETED}, {@code FAILED} or {@code CANCELLED}
 * @param externalReference opaque reference sent with the request, or null
 */
public record GradingInferenceStatusEvent(UUID eventId, UUID inferenceId, String status,
                                          String externalReference) {
}
