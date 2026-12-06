package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Spring Data repository for the academic content of cohorts. */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface CourseContentRepository extends JpaRepository<CourseContent, UUID> {

    /** Entity-graph path of the course cohort relation. */
    String COURSE_COHORT = "courseCohort";

    /** Entity-graph path of the course section relation. */
    String COURSE_SECTION = "courseSection";

    /**
     * Counts the other contents pinned to a commit; they share its cache.
     * @param id content left out of the count
     * @param owner owner of the repository
     * @param name name of the repository
     * @param commitSha commit to look for
     * @return how many other contents use that commit
     */
    @Query("select count(c) from CourseContent c where c.id <> :id and c.repository.owner = :owner"
            + " and c.repository.name = :name and c.repository.commitSha = :commitSha")
    long countOtherUsesOfCommit(@Param("id") UUID id, @Param("owner") String owner,
                                @Param("name") String name, @Param("commitSha") String commitSha);

    /**
     * Loads one content with its section, so the event that announces it can
     * name the section after the request's session has closed.
     *
     * @param id content identifier
     * @return the content, if it exists
     */
    @Override
    @EntityGraph(attributePaths = {COURSE_SECTION, COURSE_COHORT})
    Optional<CourseContent> findById(UUID id);

    /**
     * Lists all content of a cohort across all sections, oldest first.
     *
     * @param courseCohortId cohort identifier
     * @param status status to keep
     * @return all cohort content in that status
     */
    List<CourseContent> findByCourseCohortIdAndStatusOrderByCreatedDatetimeAsc(
            UUID courseCohortId, CourseContentStatus status);

    /**
     * Lists the content that belongs to the cohort itself (no section), oldest first.
     *
     * @param courseCohortId cohort identifier
     * @param status status to keep
     * @return the cohort's own content in that status
     */
    List<CourseContent> findByCourseCohortIdAndCourseSectionIsNullAndStatusOrderByCreatedDatetimeAsc(
            UUID courseCohortId, CourseContentStatus status);

    /**
     * Lists the content of one section, oldest first.
     *
     * @param courseSectionId section identifier
     * @param status status to keep
     * @return the section's content in that status
     */
    List<CourseContent> findByCourseSectionIdAndStatusOrderByCreatedDatetimeAsc(
            UUID courseSectionId, CourseContentStatus status);

    /**
     * Lists the content of several sections in a single query, oldest first.
     *
     * @param courseSectionIds section identifiers
     * @return every content of those sections, whatever its status
     */
    @EntityGraph(attributePaths = {COURSE_COHORT})
    List<CourseContent> findByCourseSectionIdInOrderByCreatedDatetimeAsc(Collection<UUID> courseSectionIds);

    /**
     * Finds uploads that were never confirmed, for the cleanup job.
     *
     * @param status status to look for
     * @param before only rows created before this moment
     * @return the abandoned rows
     */
    List<CourseContent> findByStatusAndCreatedDatetimeBefore(CourseContentStatus status, LocalDateTime before);

    /**
     * Finds active content with an abandoned replacement file upload.
     *
     * @param before only rows whose pending replacement was initiated before this moment
     * @return contents with expired pending replacement uploads
     */
    List<CourseContent> findByPendingObjectKeyIsNotNullAndPendingUploadDatetimeBefore(LocalDateTime before);

    /**
     * Finds historical GitHub links without letting unrelated links fill the batch.
     *
     * @param before exclusive historical cutoff
     * @param maxAttempts rows that already failed this many times are left out
     * @param pageable bounded batch and stable ordering
     * @return GitHub link candidates that have not been handled yet
     */
    @EntityGraph(attributePaths = {COURSE_SECTION, COURSE_COHORT})
    @Query("select c from CourseContent c where c.type = 'LINK' and c.createdDatetime < :before "
            + "and c.githubRepairAttempted = false and c.githubRepairAttempts < :maxAttempts "
            + "and (lower(c.externalUrl) like 'https://github.com/%' "
            + "or lower(c.externalUrl) like 'http://github.com/%' "
            + "or lower(c.externalUrl) like 'https://www.github.com/%' "
            + "or lower(c.externalUrl) like 'http://www.github.com/%') order by c.createdDatetime asc")
    List<CourseContent> findGithubLinksForRepair(@Param("before") LocalDateTime before,
                                                  @Param("maxAttempts") int maxAttempts,
                                                  Pageable pageable);

    /**
     * Finds repositories left pending or failed by the old LINK event.
     *
     * @param before exclusive historical cutoff
     * @param maxAttempts rows that already failed this many times are left out
     * @param pageable bounded batch and stable ordering
     * @return stranded historical repositories that have not been handled yet
     */
    @EntityGraph(attributePaths = {COURSE_SECTION, COURSE_COHORT})
    @Query("select c from CourseContent c where c.type = 'GITHUB_REPO' "
            + "and (c.indexingStatus = 'PENDING' or c.indexingStatus = 'FAILED') "
            + "and c.githubRepairAttempted = false "
            + "and c.githubRepairAttempts < :maxAttempts and c.createdDatetime < :before "
            + "order by c.createdDatetime asc")
    List<CourseContent> findRepositoriesForRepair(@Param("before") LocalDateTime before,
                                                   @Param("maxAttempts") int maxAttempts,
                                                   Pageable pageable);

    /**
     * Finds ready files of the given types that were never announced to the AI tutor. Used once
     * after startup to backfill HTML pages and Markdown files created before they were indexable.
     *
     * @param types lower-case MIME types to announce
     * @return ready rows without an indexing status, oldest first
     */
    @EntityGraph(attributePaths = {COURSE_SECTION, COURSE_COHORT})
    @Query("select c from CourseContent c where c.status = 'READY' and c.indexingStatus is null "
            + "and c.contentHash is not null and lower(c.contentType) in :types "
            + "order by c.createdDatetime asc")
    List<CourseContent> findReadyWithoutIndexing(@Param("types") Collection<String> types);

    /**
     * Counts how many content records reference the given storage object key.
     *
     * @param objectKey storage object key
     * @return count of referencing records
     */
    long countByObjectKey(String objectKey);
}
