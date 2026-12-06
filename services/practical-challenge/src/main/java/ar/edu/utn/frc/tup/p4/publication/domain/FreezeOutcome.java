package ar.edu.utn.frc.tup.p4.publication.domain;

import java.util.List;

/**
 * Result of trying to freeze. A refusal carries no snapshot, so nothing half-frozen can be stored.
 * @param snapshot the snapshot, null when refused
 * @param diagnostics why it was refused or what could not be frozen
 */
@SuppressWarnings("PMD.CommentSize")
public record FreezeOutcome(PublicationSnapshot snapshot, List<PublicationDiagnostic> diagnostics) {

    /** Copies the diagnostics. */
    @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
    public FreezeOutcome {
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
    }

    /**
     * Tells whether a snapshot was produced.
     * @return {@code true} when frozen
     */
    public boolean frozen() {
        return snapshot != null;
    }
}
