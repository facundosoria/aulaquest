package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * Repository of the immutable refs of a finalized version.
 */
public interface ChallengeTemplateVersionRefJpaRepository
        extends JpaRepository<ChallengeTemplateVersionRefEntity, TemplateVersionRefKey> {

    /**
     * Reads the complete ref map of a version.
     * @param versionId version id
     * @return the refs, ordered by name
     */
    List<ChallengeTemplateVersionRefEntity> findByVersionIdOrderByRefNameAsc(UUID versionId);
}
