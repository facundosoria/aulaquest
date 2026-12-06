package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bound of the BATCH_REJECTED evidence (ING-013): the number of appends per session is
 * capped so a rejection flood cannot grow the store without bound. 0 means OPEN, the
 * contract default.
 *
 * @param maxPerSession largest number of rejection appends per session; 0 is OPEN
 */
@ConfigurationProperties(prefix = "app.assessment.ingestion.rejection-evidence")
@SuppressWarnings("PMD.CommentSize")
public record RejectionEvidenceProperties(@DefaultValue("0") int maxPerSession) {

    /** Validates the cap at startup. */
    public RejectionEvidenceProperties {
        if (maxPerSession < 0) {
            throw new IllegalArgumentException(
                    "app.assessment.ingestion.rejection-evidence.max-per-session cannot be negative");
        }
    }
}
