package ar.edu.utn.frc.tup.p4.assistant.domain;

/**
 * Fingerprints of one code block of an answer; the code itself is never kept.
 *
 * @param language language label
 * @param lines number of lines
 * @param fingerprint hash of the block
 * @param normalizedFingerprint hash of the normalised block
 */
public record CodeFragment(String language, int lines, String fingerprint, String normalizedFingerprint) {
}
