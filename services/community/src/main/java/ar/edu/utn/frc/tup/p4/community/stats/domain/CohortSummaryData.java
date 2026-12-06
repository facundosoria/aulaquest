package ar.edu.utn.frc.tup.p4.community.stats.domain;

/**
 * Public activity counters of one cohort community for members.
 *
 * @param posts total visible posts in the cohort
 * @param participants distinct users who authored visible content
 * @param unansweredQuestions visible questions without a visible answer
 * @param answeredQuestions visible questions with at least one visible answer
 * @param medianFirstResponseSeconds median seconds to the first answer, or null when there is none
 * @param activeParticipants distinct people who posted, answered or commented in the active window
 */
@SuppressWarnings("PMD.CommentSize")
public record CohortSummaryData(
        long posts,
        long participants,
        long unansweredQuestions,
        long answeredQuestions,
        Double medianFirstResponseSeconds,
        long activeParticipants
) {
}
