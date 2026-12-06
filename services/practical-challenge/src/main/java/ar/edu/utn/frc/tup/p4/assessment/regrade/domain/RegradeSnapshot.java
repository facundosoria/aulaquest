package ar.edu.utn.frc.tup.p4.assessment.regrade.domain;

/**
 * The platform commit a teacher re-correction was run from: the repository of the platform (never
 * a student repository) and the commit of the copy in it.
 *
 * @param repository the platform repository, as {@code owner/name}
 * @param sha the commit with the copy
 */
@SuppressWarnings("PMD.CommentSize")
public record RegradeSnapshot(String repository, String sha) {
}
