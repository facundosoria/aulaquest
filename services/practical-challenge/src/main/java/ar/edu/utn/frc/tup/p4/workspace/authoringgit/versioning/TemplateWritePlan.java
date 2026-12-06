package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

/**
 * Result of journaling a write intention.
 *
 * @param observedBaseline accepted version the observed map was based on; it is
 *        a newly recorded BASELINE when the ledger had drifted
 * @param expectedRefs full map after the known changes; a web CONTENT change
 *        whose sha is still unknown is not projected here
 */
public record TemplateWritePlan(TemplateVersion observedBaseline, TemplateRefMap expectedRefs) {
}
