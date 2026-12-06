package com.utn.socialnotifications.chat.directory.global;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Local copy of the global chat directory.
 *
 * <p>Both searches list only ACTIVE students and professors, never the caller, ordered by family
 * and given names. {@code words} is a {@code text[]} literal of normalized words (see
 * {@link SearchText}); a person matches when their name contains every word, in any order. An empty
 * array lists everybody.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface DirectoryPersonRepository extends JpaRepository<DirectoryPerson, UUID> {

    /** Conditions every listing shares. */
    String LISTED = """
            p.account_status = 'ACTIVE'
              AND p.role IN ('STUDENT', 'PROFESSOR')
              AND p.user_id <> :actor
              AND NOT EXISTS (SELECT 1 FROM unnest(CAST(:words AS text[])) AS w(word)
                              WHERE strpos(p.search_text, w.word) = 0)
            """;

    /** Restriction to the active members of one course. */
    String IN_COURSE = """
              AND EXISTS (SELECT 1 FROM course_membership_projection m
                          WHERE m.user_id = p.user_id AND m.course_id = :courseId AND m.active = true)
            """;

    /**
     * Lists every student and professor of the platform.
     *
     * @param actor caller, left out of the list.
     * @param words {@code text[]} literal of normalized search words.
     * @param pageable page to read; its sort is ignored.
     * @return one page of people.
     */
    @Query(value = "SELECT p.* FROM chat_directory_person p WHERE " + LISTED
            + " ORDER BY p.sort_name, p.user_id",
            countQuery = "SELECT count(*) FROM chat_directory_person p WHERE " + LISTED,
            nativeQuery = true)
    Page<DirectoryPerson> findListed(@Param("actor") UUID actor, @Param("words") String words, Pageable pageable);

    /**
     * Lists the students and professors who are active members of one course.
     *
     * @param actor caller, left out of the list.
     * @param courseId course (cohort) identifier.
     * @param words {@code text[]} literal of normalized search words.
     * @param pageable page to read; its sort is ignored.
     * @return one page of people.
     */
    @Query(value = "SELECT p.* FROM chat_directory_person p WHERE " + LISTED + IN_COURSE
            + " ORDER BY p.sort_name, p.user_id",
            countQuery = "SELECT count(*) FROM chat_directory_person p WHERE " + LISTED + IN_COURSE,
            nativeQuery = true)
    Page<DirectoryPerson> findListedInCourse(@Param("actor") UUID actor, @Param("courseId") UUID courseId,
                                             @Param("words") String words, Pageable pageable);

    /**
     * Which of these people the directory lists: active students and professors. It is also who
     * may show presence, so an admin, an inactive account or an unknown id never does.
     *
     * @param userIds people to check.
     * @return the ones listed.
     */
    @Query("""
            SELECT p.userId FROM DirectoryPerson p
            WHERE p.userId IN :userIds
              AND p.accountStatus = 'ACTIVE'
              AND p.role IN ('STUDENT', 'PROFESSOR')
            """)
    List<UUID> findListedIds(@Param("userIds") Collection<UUID> userIds);

    /**
     * Marks INACTIVE the accounts a complete reconciliation pass did not see.
     *
     * @param passStart moment the pass started; every row it saw was confirmed after it.
     * @param now moment of the update.
     * @return how many accounts changed.
     */
    @Modifying
    @Query("""
            UPDATE DirectoryPerson p
            SET p.accountStatus = 'INACTIVE', p.syncedAt = :now
            WHERE p.syncedAt < :passStart AND p.accountStatus <> 'INACTIVE'
            """)
    int deactivateNotSeenSince(@Param("passStart") Instant passStart, @Param("now") Instant now);

    /**
     * Names of some people, for the chat to show who wrote. Inactive accounts are included, since an
     * old message still names its author; admins and unknown ids are not.
     *
     * @param userIds people to name.
     * @param roles roles the chat names.
     * @return the people found.
     */
    List<DirectoryPerson> findByUserIdInAndRoleIn(Collection<UUID> userIds, Collection<String> roles);

    /**
     * Keeps the rows of accounts Users still reports as active but the pass could not read (they carry
     * no organization to read them in): they count as seen and stay, or become again, ACTIVE. Their
     * names and roles are left as they were.
     *
     * @param userIds accounts Users reported as active.
     * @param now moment of the pass.
     * @return rows touched.
     */
    @Modifying
    @Query("""
            UPDATE DirectoryPerson p
            SET p.accountStatus = 'ACTIVE', p.syncedAt = :now
            WHERE p.userId IN :userIds
            """)
    int markSeenActive(@Param("userIds") Collection<UUID> userIds, @Param("now") Instant now);

    /**
     * Tells whether at least one row is ACTIVE.
     *
     * @param accountStatus status to look for.
     * @return true when a row has that status.
     */
    boolean existsByAccountStatus(String accountStatus);
}
