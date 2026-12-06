package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/** State of one publication freeze journal row. */
@SuppressWarnings("PMD.CommentSize")
public enum PublicationRevisionStatus {
    /** Freeze recorded locally; Tema 05 has not answered yet. */
    FROZEN_PENDING,
    /** Tema 05 accepted the freeze and returned its publication identity and revision. */
    CONFIRMED,
    /** Tema 05 refused the freeze; the draft was not changed. */
    REJECTED,
    /** The draft changed after the freeze was requested, so it can no longer publish. */
    SUPERSEDED,
    /** Published before the journal existed; carries no digest, identity or revision. */
    LEGACY,
    /** Tema 05 declared this draft a v1 challenge without composition and stored nothing; it publishes
     * through the legacy content check and carries a digest but no publication identity. */
    LEGACY_DRAFT
}
