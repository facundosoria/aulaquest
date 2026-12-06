package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;
import ar.edu.utn.frc.tup.p4.entities.StudentRoster;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data repository for Course Cohort student roster entries.
 */
@Repository
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public interface StudentRosterRepository extends JpaRepository<StudentRoster, UUID> {

    /** Name of the query parameter that carries the Course Cohort identifier. */
    String COHORT_PARAM = "courseCohortId";

    /** Query parameter with the statuses of entries that did not finish. */
    String WAITING_PARAM = "waiting";

    /** HQL start of a query for roster entries. */
    String SELECT_ENTRIES = "select s from StudentRoster s ";

    /** HQL filter for the active entries of one cohort. */
    String IN_COHORT = "where s.courseCohort.id = :courseCohortId and s.active = true ";

    /** HQL order of the roster: by student number, those without one last. */
    String BY_NUMBER = "order by s.studentNumber asc nulls last, s.institutionalEmail asc";

    /** Query parameter with the date an entry must be older than. */
    String THRESHOLD_PARAM = "threshold";

    /** HQL literal of the status that waits for the users service. */
    String PENDING_SEND = "ar.edu.utn.frc.tup.p4.entities.InvitationStatus.PENDING_SEND";

    /** HQL literal of the status of an invitation that could not be published. */
    String FAILED = "ar.edu.utn.frc.tup.p4.entities.InvitationStatus.FAILED";

    /**
     * Checks whether a cohort has at least one active roster entry.
     *
     * @param courseCohortId Course Cohort identifier
     * @return true when the cohort has at least one active student
     */
    boolean existsByCourseCohortIdAndActiveTrue(UUID courseCohortId);

    /**
     * Checks whether a student number is listed in the roster of a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param studentNumber institutional student number
     * @return true when the student is listed and the entry is active
     */
    boolean existsByCourseCohortIdAndStudentNumberAndActiveTrue(
            UUID courseCohortId, String studentNumber);

    /**
     * Finds the active roster entry of a student number within a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param studentNumber institutional student number
     * @return the roster entry when the number is listed
     */
    Optional<StudentRoster> findByCourseCohortIdAndStudentNumberAndActiveTrue(
            UUID courseCohortId, String studentNumber);

    /**
     * Lists the student numbers recorded for a Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return active student numbers of the Course Cohort
     */
    @Query("select s.studentNumber from StudentRoster s "
            + "where s.courseCohort.id = :courseCohortId and s.active = true")
    List<String> findStudentNumbersByCourseCohortIdAndActiveTrue(
            @Param(COHORT_PARAM) UUID courseCohortId);

    /**
     * Counts the active roster entries of a cohort, with or without student number.
     *
     * @param courseCohortId Course Cohort identifier
     * @return number of active roster entries
     */
    long countByCourseCohortIdAndActiveTrue(UUID courseCohortId);

    /**
     * Lists the institutional emails of the active roster entries of a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return emails as stored, in no particular order
     */
    @Query("select s.institutionalEmail from StudentRoster s "
            + "where s.courseCohort.id = :courseCohortId and s.active = true")
    List<String> findInstitutionalEmailsByCourseCohortIdAndActiveTrue(
            @Param(COHORT_PARAM) UUID courseCohortId);

    /**
     * Lists the active students registered for a Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return active roster entries of the Course Cohort ordered by student
     *         number, those without one last, then by email
     */
    @Query(SELECT_ENTRIES
            + IN_COHORT
            + BY_NUMBER)
    List<StudentRoster> findByCourseCohortIdAndActiveTrueOrderByStudentNumberAsc(
            @Param(COHORT_PARAM) UUID courseCohortId);

    /**
     * Checks whether an email is listed in a cohort roster (case-insensitive).
     * @param courseCohortId Course Cohort identifier
     * @param institutionalEmail institutional email to look up
     * @return true when the email is listed and the entry is active
     */
    boolean existsByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(
            UUID courseCohortId, String institutionalEmail);

    /**
     * Finds a roster entry by institutional email, the key the users service
     * uses to ask whether a student belongs to a cohort.
     * @param courseCohortId Course Cohort identifier
     * @param institutionalEmail institutional email to look up
     * @return the active roster entry if present
     */
    Optional<StudentRoster> findByCourseCohortIdAndInstitutionalEmailIgnoreCaseAndActiveTrue(
            UUID courseCohortId, String institutionalEmail);

    /**
     * Reads one page of the active roster of a Course Cohort. The course_cohort
     * association is lazy, so listing never fetches it. The order is fixed here
     * so paging stays stable.
     * @param courseCohortId Course Cohort identifier
     * @param pageable requested page
     * @return page of active roster entries
     */
    @Query(SELECT_ENTRIES
            + IN_COHORT
            + BY_NUMBER)
    Page<StudentRoster> findRosterPage(
            @Param(COHORT_PARAM) UUID courseCohortId, Pageable pageable);

    /**
     * Reads one page of the active roster of a Course Cohort, keeping the
     * entries whose student number or email contains the term, case insensitively.
     * @param courseCohortId Course Cohort identifier
     * @param searchPattern lowercase term wrapped in wildcards
     * @param pageable requested page
     * @return page of matching active roster entries
     */
    @Query(SELECT_ENTRIES
            + IN_COHORT
            + "and (lower(s.studentNumber) like :searchPattern "
            + "or lower(s.institutionalEmail) like :searchPattern) "
            + BY_NUMBER)
    Page<StudentRoster> findRosterPageMatching(
            @Param(COHORT_PARAM) UUID courseCohortId,
            @Param("searchPattern") String searchPattern,
            Pageable pageable);

    /**
     * Reads one page of the active roster keeping the entries in an invitation status.
     * @param courseCohortId Course Cohort identifier
     * @param status invitation status to keep
     * @param pageable requested page
     * @return page of matching active roster entries
     */
    @Query(SELECT_ENTRIES
            + IN_COHORT
            + "and s.invitationStatus = :status "
            + BY_NUMBER)
    Page<StudentRoster> findRosterPageByStatus(@Param(COHORT_PARAM) UUID courseCohortId,
            @Param("status") InvitationStatus status, Pageable pageable);

    /**
     * Reads one page of the active roster matching a term and an invitation status.
     * @param courseCohortId Course Cohort identifier
     * @param searchPattern lowercase term wrapped in wildcards
     * @param status invitation status to keep
     * @param pageable requested page
     * @return page of matching active roster entries
     */
    @Query(SELECT_ENTRIES
            + IN_COHORT
            + "and s.invitationStatus = :status "
            + "and (lower(s.studentNumber) like :searchPattern "
            + "or lower(s.institutionalEmail) like :searchPattern) "
            + BY_NUMBER)
    Page<StudentRoster> findRosterPageMatchingByStatus(@Param(COHORT_PARAM) UUID courseCohortId,
            @Param("searchPattern") String searchPattern, @Param("status") InvitationStatus status,
            Pageable pageable);

    /**
     * Reads one page of the active roster keeping the entries that contain the
     * term or whose email is one of the given ones, which is how a name is
     * searched: the emails are the accounts whose name matched.
     * @param courseCohortId Course Cohort identifier
     * @param searchPattern lowercase term wrapped in wildcards
     * @param emails lowercase emails that also match; never empty
     * @param pageable requested page
     * @return page of matching active roster entries
     */
    @Query(SELECT_ENTRIES
            + IN_COHORT
            + "and (lower(s.studentNumber) like :searchPattern "
            + "or lower(s.institutionalEmail) like :searchPattern "
            + "or lower(s.institutionalEmail) in :emails) "
            + BY_NUMBER)
    Page<StudentRoster> findRosterPageMatchingOrEmailIn(@Param(COHORT_PARAM) UUID courseCohortId,
            @Param("searchPattern") String searchPattern, @Param("emails") Collection<String> emails,
            Pageable pageable);

    /**
     * Same as {@link #findRosterPageMatchingOrEmailIn} within one invitation status.
     * @param courseCohortId Course Cohort identifier
     * @param searchPattern lowercase term wrapped in wildcards
     * @param emails lowercase emails that also match; never empty
     * @param status invitation status to keep
     * @param pageable requested page
     * @return page of matching active roster entries
     */
    @Query(SELECT_ENTRIES
            + IN_COHORT
            + "and s.invitationStatus = :status "
            + "and (lower(s.studentNumber) like :searchPattern "
            + "or lower(s.institutionalEmail) like :searchPattern "
            + "or lower(s.institutionalEmail) in :emails) "
            + BY_NUMBER)
    Page<StudentRoster> findRosterPageMatchingOrEmailInByStatus(@Param(COHORT_PARAM) UUID courseCohortId,
            @Param("searchPattern") String searchPattern, @Param("emails") Collection<String> emails,
            @Param("status") InvitationStatus status, Pageable pageable);

    /**
     * Counts the active entries of a cohort per invitation status.
     * @param courseCohortId Course Cohort identifier
     * @return rows of status and count, only for the statuses that have entries
     */
    @Query("select s.invitationStatus, count(s) from StudentRoster s "
            + IN_COHORT
            + "group by s.invitationStatus")
    List<Object[]> countByInvitationStatus(@Param(COHORT_PARAM) UUID courseCohortId);

    /**
     * Counts the entries still waiting whose link expired before the moment.
     * @param courseCohortId Course Cohort identifier
     * @param waiting statuses of entries that did not finish
     * @param moment links that expired before this are counted
     * @return number of entries with an expired link
     */
    @Query("select count(s) from StudentRoster s "
            + IN_COHORT
            + "and s.invitationStatus in :waiting and s.linkExpiresAt < :moment")
    long countExpired(@Param(COHORT_PARAM) UUID courseCohortId,
            @Param(WAITING_PARAM) Collection<InvitationStatus> waiting, @Param("moment") Instant moment);

    /**
     * Counts the entries waiting since before the threshold, counted from the
     * last mail sent or, when none was reported, from the invitation.
     * @param courseCohortId Course Cohort identifier
     * @param waiting statuses of entries that did not finish
     * @param threshold entries waiting since before this are counted
     * @return number of entries that did not finish in time
     */
    @Query("select count(s) from StudentRoster s "
            + IN_COHORT
            + "and s.invitationStatus in :waiting "
            + "and coalesce(s.lastSentAt, s.invitedAt) < :threshold")
    long countUnfinished(@Param(COHORT_PARAM) UUID courseCohortId,
            @Param(WAITING_PARAM) Collection<InvitationStatus> waiting, @Param(THRESHOLD_PARAM) Instant threshold);

    /**
     * Lists the active entries in any of the statuses, ordered by email.
     * @param courseCohortId Course Cohort identifier
     * @param statuses invitation statuses to keep
     * @return matching entries
     */
    List<StudentRoster> findByCourseCohortIdAndInvitationStatusInAndActiveTrueOrderByInstitutionalEmailAsc(
            UUID courseCohortId, Collection<InvitationStatus> statuses);

    /**
     * Lists the cohorts that have waiting entries nobody was alerted about.
     * @param waiting statuses of entries that did not finish
     * @return identifiers of the cohorts to look at
     */
    @Query("select distinct s.courseCohort.id from StudentRoster s "
            + "where s.active = true and s.alertedAt is null and s.invitationStatus in :waiting")
    List<UUID> findCohortIdsWithUnalertedEntries(@Param(WAITING_PARAM) Collection<InvitationStatus> waiting);

    /**
     * Lists the entries of a cohort that waited since before the threshold
     * and whose professor was not alerted yet.
     * @param courseCohortId Course Cohort identifier
     * @param waiting statuses of entries that did not finish
     * @param threshold entries waiting since before this are listed
     * @return entries the professor should hear about
     */
    @Query(SELECT_ENTRIES
            + "where s.courseCohort.id = :courseCohortId and s.active = true and s.alertedAt is null "
            + "and s.invitationStatus in :waiting and coalesce(s.lastSentAt, s.invitedAt) < :threshold "
            + "order by s.institutionalEmail asc")
    List<StudentRoster> findUnalerted(@Param(COHORT_PARAM) UUID courseCohortId,
            @Param(WAITING_PARAM) Collection<InvitationStatus> waiting, @Param(THRESHOLD_PARAM) Instant threshold);

    /**
     * Marks entries as alerted. The update is the claim: an instance that
     * loses the race alerts nobody.
     * @param ids entries to mark
     * @param now moment of the alert
     * @return number of entries that were claimed
     */
    @Modifying(clearAutomatically = true)
    @Query("update StudentRoster s set s.alertedAt = :now, s.lastUpdatedDatetime = local datetime "
            + "where s.id in :ids and s.alertedAt is null")
    int claimForAlert(@Param("ids") Collection<UUID> ids, @Param("now") Instant now);

    /**
     * Counts the active entries of every cohort per invitation status.
     * @return rows of status and count, only for the statuses that have entries
     */
    @Query("select s.invitationStatus, count(s) from StudentRoster s "
            + "where s.active = true group by s.invitationStatus")
    List<Object[]> countAllByInvitationStatus();

    /**
     * Counts the entries that wait for the users service since before the threshold.
     * @param threshold last attempt must be older than this
     * @return number of stalled entries
     */
    @Query("select count(s) from StudentRoster s where s.active = true "
            + "and s.invitationStatus = " + PENDING_SEND + " and s.lastAttemptAt < :threshold")
    long countStalledPending(@Param(THRESHOLD_PARAM) Instant threshold);

    /**
     * Finds the moment Notifications last reported a mail as sent.
     * @return the most recent report, null when there is none
     */
    @Query("select max(s.lastSentAt) from StudentRoster s")
    Instant findLatestSentAt();

    /**
     * Lists the entries, removed too, of a cohort and email holding the link.
     * @param courseCohortId Course Cohort identifier
     * @param institutionalEmail email of the entry being classified
     * @param from earliest expiry of the same link
     * @param to latest expiry of the same link
     * @return the holders of the link, the latest mailed first
     */
    @Query(SELECT_ENTRIES
            + "where s.courseCohort.id = :courseCohortId "
            + "and lower(s.institutionalEmail) = lower(:email) "
            + "and s.linkExpiresAt between :from and :to "
            + "order by s.lastSentAt desc nulls last")
    List<StudentRoster> findHoldersOfTheSameLink(@Param(COHORT_PARAM) UUID courseCohortId,
            @Param("email") String institutionalEmail, @Param("from") Instant from, @Param("to") Instant to);

    /**
     * Finds an active roster entry by its identifier.
     * @param id roster entry identifier
     * @return the entry when it exists and is active
     */
    Optional<StudentRoster> findByIdAndActiveTrue(UUID id);

    /**
     * Lists the active entries of a cohort whose invitation is in a status, in
     * the order they were loaded so batches are stable.
     * @param courseCohortId Course Cohort identifier
     * @param status invitation status to keep
     * @return matching entries
     */
    List<StudentRoster> findByCourseCohortIdAndInvitationStatusAndActiveTrueOrderByCreatedDatetimeAscIdAsc(
            UUID courseCohortId, InvitationStatus status);

    /**
     * Lists the given active entries of a cohort, ignoring ids that belong elsewhere.
     * @param ids roster entry identifiers
     * @param courseCohortId Course Cohort identifier
     * @return the entries that exist, are active and belong to the cohort
     */
    List<StudentRoster> findByIdInAndCourseCohortIdAndActiveTrue(
            Collection<UUID> ids, UUID courseCohortId);

    /**
     * Lists the batches that stayed unconfirmed since before the threshold.
     * @param status status that waits for the users service
     * @param threshold last attempt must be older than this
     * @return identifiers of the stalled batches
     */
    @Query("select distinct s.lastBatchId from StudentRoster s "
            + "where s.invitationStatus = :status and s.active = true "
            + "and s.lastBatchId is not null and s.lastAttemptAt < :threshold")
    List<UUID> findStalledBatchIds(
            @Param("status") InvitationStatus status, @Param(THRESHOLD_PARAM) Instant threshold);

    /**
     * Claims the stalled entries of a batch for one retry.
     * @param batchId batch to retry
     * @param now moment of the attempt, stored as the last attempt
     * @param threshold last attempt must be older than this
     * @param maxAttempts attempts after which an entry is given up
     * @return number of entries claimed
     */
    @Modifying(clearAutomatically = true)
    @Query("update StudentRoster s set s.sendAttempts = s.sendAttempts + 1, "
            + "s.lastAttemptAt = :now, s.lastUpdatedDatetime = local datetime "
            + "where s.lastBatchId = :batchId and s.active = true "
            + "and s.invitationStatus = " + PENDING_SEND
            + " and s.lastAttemptAt < :threshold and s.sendAttempts < :maxAttempts")
    int claimBatchForRetry(@Param("batchId") UUID batchId, @Param("now") Instant now,
                           @Param(THRESHOLD_PARAM) Instant threshold, @Param("maxAttempts") int maxAttempts);

    /**
     * Gives up the entries that ran out of attempts without an answer.
     * @param reason why they were given up
     * @param now moment they were given up
     * @param threshold last attempt must be older than this
     * @param maxAttempts attempts after which an entry is given up
     * @return number of entries given up
     */
    @Modifying(clearAutomatically = true)
    @Query("update StudentRoster s set s.invitationStatus = " + FAILED + ", s.bounceReason = :reason, "
            + "s.bouncedAt = :now, s.lastUpdatedDatetime = local datetime "
            + "where s.invitationStatus = " + PENDING_SEND + " and s.active = true "
            + "and s.lastAttemptAt < :threshold and s.sendAttempts >= :maxAttempts")
    int failExhausted(@Param("reason") String reason, @Param("now") Instant now,
                      @Param(THRESHOLD_PARAM) Instant threshold, @Param("maxAttempts") int maxAttempts);

    /**
     * Reads back the entries one retry just claimed.
     * @param batchId batch that was retried
     * @param status status that waits for the users service
     * @param lastAttemptAt moment stored by the claim
     * @return the claimed entries
     */
    List<StudentRoster> findByLastBatchIdAndInvitationStatusAndLastAttemptAtAndActiveTrue(
            UUID batchId, InvitationStatus status, Instant lastAttemptAt);
}
