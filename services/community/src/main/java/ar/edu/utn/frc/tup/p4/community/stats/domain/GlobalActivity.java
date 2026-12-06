package ar.edu.utn.frc.tup.p4.community.stats.domain;

/**
 * Raw counters of global community activity across an organization, as read from the database.
 *
 * @param posts visible posts
 * @param questions visible questions
 * @param questionsUnanswered visible questions without a visible answer
 * @param answers visible answers
 * @param answersValidatedByTeacher visible answers with the teacher seal
 * @param openReports reports waiting for a moderator
 * @param activeParticipants7d distinct people who posted, answered or commented in the window
 * @param cohortsWithActivity7d distinct cohorts with visible activity in the window
 */
@SuppressWarnings("PMD.CommentSize")
public record GlobalActivity(
        long posts,
        long questions,
        long questionsUnanswered,
        long answers,
        long answersValidatedByTeacher,
        long openReports,
        long activeParticipants7d,
        long cohortsWithActivity7d
) {
}
