package com.utn.socialnotifications.bienestar.repository;

import com.utn.socialnotifications.bienestar.model.WellbeingDailySnapshot;
import com.utn.socialnotifications.bienestar.model.WellbeingDailySnapshotId;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for the daily wellbeing snapshots.
 */
@SuppressWarnings("PMD.CommentSize")
public interface WellbeingDailySnapshotRepository
        extends JpaRepository<WellbeingDailySnapshot, WellbeingDailySnapshotId> {

    /**
     * Finds the snapshot of one day.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param snapshotDate day of the snapshot.
     * @return the row when it exists.
     */
    Optional<WellbeingDailySnapshot> findByStudentIdAndCourseIdAndSnapshotDate(
            UUID studentId, UUID courseId, LocalDate snapshotDate);

    /**
     * Finds the snapshots of the last days, oldest first.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param from first day included.
     * @return snapshots ordered by day.
     */
    List<WellbeingDailySnapshot> findByStudentIdAndCourseIdAndSnapshotDateGreaterThanEqualOrderBySnapshotDateAsc(
            UUID studentId, UUID courseId, LocalDate from);

    /**
     * Finds the latest snapshot at or before a day.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param snapshotDate last day included.
     * @return the latest snapshot when one exists.
     */
    Optional<WellbeingDailySnapshot> findTopByStudentIdAndCourseIdAndSnapshotDateLessThanEqualOrderBySnapshotDateDesc(
            UUID studentId, UUID courseId, LocalDate snapshotDate);
}
