package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One item of the timeline read model (CON-502).
 *
 * @param eventId the event
 * @param sessionId the session it belongs to
 * @param type the event type
 * @param serverTs the server timestamp, the primary time (DSH-008)
 * @param clientTs the client timestamp, secondary
 * @param confidence the projected confidence label, assigned at read time (CON-500)
 * @param confidenceExplanation the one meaning the panel shows for the label
 * @param confidenceReferences the server facts that support a corroboration, empty otherwise
 * @param source the event source
 * @param summary the one-line human summary
 * @param payloadAvailable whether a payload is stored and not erased
 * @param payloadErased whether the payload was erased (CON-008)
 * @param flagCodes the codes of the flags that reference this event
 * @param preview the bounded identity of the fact, for the list
 */
@SuppressWarnings("PMD.CommentSize")
public record TimelineItem(UUID eventId, UUID sessionId, String type, Instant serverTs, Instant clientTs,
        String confidence, String confidenceExplanation, List<UUID> confidenceReferences, String source,
        String summary, boolean payloadAvailable, boolean payloadErased, List<String> flagCodes,
        TimelinePreview preview) {
}
