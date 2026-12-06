package ar.edu.utn.frc.tup.p4.vpcr.diff;

/** Immutable source and target contents for one relative file path.
 * @param path relative path
 * @param original original content
 * @param modified modified content
 */
public record DiffInput(String path, String original, String modified) { }
