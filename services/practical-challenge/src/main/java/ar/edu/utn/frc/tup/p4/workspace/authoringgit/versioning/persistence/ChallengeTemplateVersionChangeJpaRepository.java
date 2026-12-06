package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * Repository of the journaled ref changes of an operation.
 */
public interface ChallengeTemplateVersionChangeJpaRepository
        extends JpaRepository<ChallengeTemplateVersionChangeEntity, TemplateVersionRefKey> {

    /**
     * Reads the changes of an operation.
     * @param versionId version id
     * @return the changes, ordered by ref name
     */
    List<ChallengeTemplateVersionChangeEntity> findByVersionIdOrderByRefNameAsc(UUID versionId);
}
