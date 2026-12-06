package com.utn.socialnotifications.notifications.repository;

import com.utn.socialnotifications.notifications.model.StudentProfileStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for student profile status projection.
 */
public interface StudentProfileStatusRepository extends JpaRepository<StudentProfileStatus, UUID> {

    /**
     * Finds all active student profile status projections.
     *
     * @return list of active student profile projections.
     */
    List<StudentProfileStatus> findByActiveTrue();
}
