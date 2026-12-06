package ar.edu.utn.frc.tup.p4.community.stats.domain;

/**
 * Raw counters of a cohort community, as read from the database.
 *
 * @param posts visible posts
 * @param unansweredQuestions visible questions without a visible answer
 * @param answeredQuestions visible questions with at least one visible answer
 * @param medianFirstResponseSeconds median seconds to the first answer, or null when there is none
 * @param answersValidatedByTeacher visible answers with the teacher seal
 * @param openReports reports waiting for a moderator
 * @param activeParticipants distinct people who posted, answered or commented in the window
 * @param resolvedQuestions visible questions with a visible accepted answer
 */
@SuppressWarnings("PMD.CommentSize")
public record CohortActivity(
        long posts,
        long unansweredQuestions,
        long answeredQuestions,
        Double medianFirstResponseSeconds,
        long answersValidatedByTeacher,
        long openReports,
        long activeParticipants,
        long resolvedQuestions
) {
}
