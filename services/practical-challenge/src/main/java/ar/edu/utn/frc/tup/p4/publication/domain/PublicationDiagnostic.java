package ar.edu.utn.frc.tup.p4.publication.domain;

/**
 * One reason a freeze was refused or a fact could not be frozen.
 * @param code stable machine code
 * @param componentId the component it concerns, null when it concerns the publication
 * @param message safe human readable text, never file content
 */
@SuppressWarnings("PMD.CommentSize")
public record PublicationDiagnostic(String code, String componentId, String message) {
}
