package ar.edu.utn.frc.tup.p4.community.stats.domain;

/**
 * Visible content of one cohort authored by one user, as read from the database.
 *
 * @param questions visible question posts
 * @param answers visible answers on visible posts
 * @param acceptedAnswers visible answers marked as accepted
 * @param teacherValidatedAnswers visible answers with the teacher seal
 */
@SuppressWarnings("PMD.CommentSize")
public record UserParticipation(long questions, long answers, long acceptedAnswers, long teacherValidatedAnswers) {
}
