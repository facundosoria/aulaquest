package ar.edu.utn.frc.tup.p4.assessment.similarity.domain;

/**
 * A text file of a submission or of the starter.
 *
 * @param path path relative to the editor root
 * @param content decoded text
 */
public record SourceText(String path, String content) {
}
