package ar.edu.utn.frc.tup.p4.community.moderation.repositories;

import ar.edu.utn.frc.tup.p4.community.moderation.entities.ContentReportEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA repository for content reports.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface ContentReportJpaRepository extends JpaRepository<ContentReportEntity, UUID> {

    /**
     * Tells whether a user already has a report in a given state on a target, used to reject
     * duplicated pending reports.
     *
     * @param reporterUserId identifier of the reporting user
     * @param targetType kind of reported content
     * @param targetId identifier of the reported content
     * @param status report status to match, for example 'PENDING'
     * @return true when a matching report already exists
     */
    boolean existsByReporterUserIdAndTargetTypeAndTargetIdAndStatus(
            UUID reporterUserId, String targetType, UUID targetId, String status);

    /**
     * Tells whether a cohort has any report in a given status, used to notify moderators only
     * when its pending queue stops being empty.
     *
     * @param cohortId cohort whose reports are checked
     * @param status status to match, for example 'PENDING'
     * @return true when the cohort has at least one matching report
     */
    boolean existsByCohortIdAndStatus(UUID cohortId, String status);

    /**
     * Finds the reports of a cohort in a given status, newest first, backing the moderation
     * tray. The search term is applied afterwards, in memory, because it also matches the
     * resolved author names and a date typed by the moderator, which the query cannot see.
     *
     * @param cohortId cohort whose reports are listed
     * @param status status to filter, for example 'PENDING'
     * @return the matching reports, newest first
     */
    List<ContentReportEntity> findByCohortIdAndStatusOrderByCreatedAtDesc(UUID cohortId, String status);

    /**
     * Finds the reports that point at one piece of content in a given status, used to close
     * together every pending report of the content a moderator just decided on.
     *
     * @param cohortId cohort of the reported content
     * @param targetType kind of reported content
     * @param targetId identifier of the reported content
     * @param status status to match, for example 'PENDING'
     * @return the matching reports, in no particular order
     */
    List<ContentReportEntity> findByCohortIdAndTargetTypeAndTargetIdAndStatus(
            UUID cohortId, String targetType, UUID targetId, String status);
}
