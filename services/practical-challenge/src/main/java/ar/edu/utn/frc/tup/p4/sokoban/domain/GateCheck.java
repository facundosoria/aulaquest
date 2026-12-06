package ar.edu.utn.frc.tup.p4.sokoban.domain;

/**
 * One requirement of a gate: a regular expression the submitted snippet must contain.
 * @param pattern the regular expression, matched anywhere in the snippet and case-sensitive
 * @param missingMessage what the student is told when the snippet does not match
 */
@SuppressWarnings("PMD.CommentSize")
public record GateCheck(String pattern, String missingMessage) {
}
