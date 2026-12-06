package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttendanceExitScanner;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence of the phones enabled to scan exit passes. */
@SuppressWarnings("PMD.CommentSize")
@Repository
public interface AttendanceExitScannerRepository extends JpaRepository<AttendanceExitScanner, UUID> {

    /**
     * Lists the phones of one class, in the order they were enabled.
     *
     * @param classSessionId class identifier
     * @return the phones of the class
     */
    List<AttendanceExitScanner> findByClassSessionIdOrderByNumberAsc(UUID classSessionId);

    /**
     * Phone whose pairing code has a given hash.
     *
     * @param pairingCodeHash hash of the code shown on screen
     * @return the phone, if any
     */
    Optional<AttendanceExitScanner> findByPairingCodeHash(String pairingCodeHash);

    /**
     * Phone whose credential has a given hash.
     *
     * @param credentialHash hash of the credential the phone sent
     * @return the phone, if any
     */
    Optional<AttendanceExitScanner> findByCredentialHash(String credentialHash);

    /**
     * Counts the phones ever enabled in a class, removed ones included.
     *
     * @param classSessionId class identifier
     * @return how many phones the class had
     */
    long countByClassSessionId(UUID classSessionId);

    /**
     * Links a phone to a pairing code that nobody used yet. Done in one statement, so two
     * phones scanning the same code at once cannot both be enabled.
     *
     * @param id phone identifier
     * @param credentialHash hash of the credential given to the phone
     * @param now moment of the pairing
     * @return 1 when the phone was linked, 0 when the code was already used or removed
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
        UPDATE AttendanceExitScanner s
        SET s.credentialHash = :credentialHash, s.pairedAt = :now, s.lastUsedAt = :now
        WHERE s.id = :id AND s.pairedAt IS NULL AND s.revokedAt IS NULL
    """)
    int pair(@Param("id") UUID id, @Param("credentialHash") String credentialHash,
             @Param("now") LocalDateTime now);
}
