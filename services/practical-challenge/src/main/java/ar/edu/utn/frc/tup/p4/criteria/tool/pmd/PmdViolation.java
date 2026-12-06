package ar.edu.utn.frc.tup.p4.criteria.tool.pmd;

/**
 * One violation PMD found in a file of the solution.
 *
 * @param file path of the file, as it was handed to PMD
 * @param line line where the violation starts
 * @param rule name of the rule
 * @param message the message of PMD, in English
 * @param methodName method the violation is in, or null
 * @param className class the violation is in, or null
 * @param variableName variable the violation is about, or null
 */
@SuppressWarnings("PMD.CommentSize")
public record PmdViolation(String file, int line, String rule, String message, String methodName,
        String className, String variableName) {
}
