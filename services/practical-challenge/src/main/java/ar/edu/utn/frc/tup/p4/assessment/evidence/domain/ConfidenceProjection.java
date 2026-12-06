package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

import java.util.List;
import java.util.UUID;

/**
 * The read-time presentation of a stored confidence label (CON-500). It never replaces
 * the stored row: the event keeps the label ingestion wrote and this projection exists
 * only in the read model.
 *
 * @param label ATTESTED, CLIENT_REPORTED or CORROBORATED
 * @param explanation the single meaning the panel shows for the label
 * @param references the server facts that support a corroboration, empty otherwise
 */
@SuppressWarnings("PMD.CommentSize")
public record ConfidenceProjection(String label, String explanation, List<UUID> references) {

    /** Copies the references, so the projection stays immutable. */
    public ConfidenceProjection {
        references = List.copyOf(references);
    }
}
