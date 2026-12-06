package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Repository interface for managing base templates.
 */
@Repository
public interface BaseTemplateRepository extends JpaRepository<BaseTemplateEntity, Long> {

    /**
     * Resolves a template offered to professors at publish time.
     *
     * @param templateId template business key
     * @return active, non-deleted template if present
     */
    Optional<BaseTemplateEntity> findByTemplateIdAndActiveTrueAndDeletedFalse(String templateId);

    /**
     * Finds the templates whose business key is among the given ones,
     * regardless of their active or deleted state.
     *
     * @param templateIds template identifiers to look up
     * @return the templates that already exist
     */
    List<BaseTemplateEntity> findByTemplateIdIn(Collection<String> templateIds);

    /**
     * Finds the templates the Market team currently offers to professors:
     * active and not soft-deleted, in insertion order.
     *
     * @return the active templates ordered by id
     */
    List<BaseTemplateEntity> findByActiveTrueAndDeletedFalseOrderByIdAsc();
}
