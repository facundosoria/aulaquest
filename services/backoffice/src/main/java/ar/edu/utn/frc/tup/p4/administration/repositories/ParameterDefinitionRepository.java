package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Spring Data JPA repository for {@link ParameterDefinition}.
 */
@Repository
public interface ParameterDefinitionRepository extends JpaRepository<ParameterDefinition, String> {

    /**
     * Finds definitions by classification, ordered by key.
     *
     * @param parameterType classification to filter by
     * @return list of matching parameter definitions ordered by key
     */
    List<ParameterDefinition> findByParameterTypeOrderByParamKeyAsc(String parameterType);

    /**
     * Finds definitions by classification and status, ordered by key.
     *
     * @param parameterType classification to filter by
     * @param status status to filter by (e.g. ACTIVE)
     * @return list of matching parameter definitions ordered by key
     */
    List<ParameterDefinition> findByParameterTypeAndStatusOrderByParamKeyAsc(String parameterType, String status);

    /**
     * Finds definitions filtered by status (ACTIVE or DEPRECATED).
     *
     * @param status status to filter by
     * @return list of matching parameter definitions
     */
    List<ParameterDefinition> findByStatus(String status);
}
