package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ProcessedInvitationEvent;
import ar.edu.utn.frc.tup.p4.entities.ProcessedInvitationEventId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data repository for the invitation events already applied.
 */
@Repository
public interface ProcessedInvitationEventRepository
        extends JpaRepository<ProcessedInvitationEvent, ProcessedInvitationEventId> {
}
