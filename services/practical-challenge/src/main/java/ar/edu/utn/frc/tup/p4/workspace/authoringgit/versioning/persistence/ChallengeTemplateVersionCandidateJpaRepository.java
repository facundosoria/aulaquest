package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * Repository of the prepared commit candidates of a pending web write.
 */
public interface ChallengeTemplateVersionCandidateJpaRepository
        extends JpaRepository<ChallengeTemplateVersionCandidateEntity,
                TemplateVersionRefKey> {

    /**
     * Reads the candidates of an operation.
     * @param versionId version id
     * @return the candidates, ordered by ref name
     */
    List<ChallengeTemplateVersionCandidateEntity> findByVersionIdOrderByRefNameAsc(UUID versionId);
}
