package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.RepositoryNameReservationEntity;
import ar.edu.utn.frc.tup.p4.entities.RepositoryNameReservationEntity.Kind;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

/** JPA repository of {@link RepositoryNameReservationEntity}. */
@SuppressWarnings("PMD.CommentSize")
public interface RepositoryNameReservationJpaRepository
        extends JpaRepository<RepositoryNameReservationEntity, String> {

    /**
     * Finds the reservation owned by a trusted resource.
     * @param kind resource kind
     * @param ownerId challenge id or attempt id
     * @return the reservation, if present
     */
    Optional<RepositoryNameReservationEntity> findByKindAndOwnerId(Kind kind, String ownerId);

    /**
     * Tells whether a canonical name is already reserved.
     * @param canonicalRepositoryName the lowercase name
     * @return true when the name is taken
     */
    boolean existsByCanonicalRepositoryName(String canonicalRepositoryName);

    /**
     * Reads the highest attempt ordinal reserved for a student in a challenge.
     * @param kind resource kind, always {@link Kind#ATTEMPT}
     * @param practicalChallengeId the challenge id
     * @param studentId the student id
     * @return the highest ordinal, or null when the student has no attempt yet
     */
    @Query("select max(r.academicOrdinal) from RepositoryNameReservationEntity r "
            + "where r.kind = :kind and r.practicalChallengeId = :practicalChallengeId and r.studentId = :studentId")
    Integer findMaxAcademicOrdinal(@Param("kind") Kind kind,
            @Param("practicalChallengeId") String practicalChallengeId,
            @Param("studentId") String studentId);

    /**
     * Deletes attempt reservations inside the window whose attempt row never materialized.
     * The attempt is re-checked in the same statement, so a row that is already committed is never
     * released; the window, not this subquery, is what protects an opening still in flight.
     * @param cutoff reservations created at or before this instant are candidates
     * @param floor reservations created before this instant are outside the window
     * @return number of released reservations
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "delete from repository_name_reservations"
            + " where reservation_kind = 'ATTEMPT' and created_at <= :cutoff and created_at >= :floor"
            + " and not exists (select 1 from attempts a where a.attempt_id = repository_name_reservations.owner_id)",
            nativeQuery = true)
    int deleteOrphanAttemptReservations(@Param("cutoff") Instant cutoff, @Param("floor") Instant floor);
}
