package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/**
 * Repository of the operator quiescence evidence of a reconciled write.
 */
public interface ChallengeTemplateVersionRecoveryJpaRepository
        extends JpaRepository<ChallengeTemplateVersionRecoveryEntity, UUID> {
}
