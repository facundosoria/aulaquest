package ar.edu.utn.frc.tup.p4.criteria.model;

/**
 * One finding that backs the score of a criterion.
 *
 * @param file path of the file, or null when the finding is about the project
 * @param line line of the finding, or null when it has none
 * @param rule id of the rule that raised it
 * @param message what was found, in Spanish
 */
public record Evidence(String file, Integer line, String rule, String message) {
}
