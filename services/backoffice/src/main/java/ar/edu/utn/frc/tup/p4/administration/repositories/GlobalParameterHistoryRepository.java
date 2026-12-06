package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.GlobalParameterHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA repository for the {@link GlobalParameterHistory} entity.
 * The specifications back the filters of the administrative audit (GET /audit).
 */
@Repository
public interface GlobalParameterHistoryRepository extends JpaRepository<GlobalParameterHistory, UUID>,
        JpaSpecificationExecutor<GlobalParameterHistory> {

    /**
     * Retrieves the chronological change history of a parameter.
     *
     * @param paramKey parameter key
     * @return list of history records ordered by ascending version
     */
    List<GlobalParameterHistory> findByParamKeyOrderByVersionAsc(String paramKey);

    /**
     * Retrieves one page of the change history of a parameter, newest first.
     *
     * @param paramKey parameter key
     * @param pageable page and size to read
     * @return page of history records ordered by descending version
     */
    Page<GlobalParameterHistory> findByParamKeyOrderByVersionDesc(String paramKey, Pageable pageable);

    /**
     * Reads the version right before a given one of a parameter.
     *
     * @param paramKey parameter key
     * @param version version the predecessor must be lower than
     * @return the highest-version row below the given version, if any
     */
    Optional<GlobalParameterHistory> findTopByParamKeyAndVersionLessThanOrderByVersionDesc(
            String paramKey, Integer version);
}
