package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.SystemParameter;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Spring Data repository for the system_parameter catalog.
 */
@Repository
public interface SystemParameterRepository extends JpaRepository<SystemParameter, UUID> {

    /**
     * Lists the active codes of a catalog in their seeded order.
     *
     * @param category catalog name, such as FINAL_ACADEMIC_STATUS
     * @return active codes of the catalog
     */
    @Query("SELECT parameter.code FROM SystemParameter parameter "
            + "WHERE parameter.category = :category AND parameter.active = true "
            + "ORDER BY parameter.createdDatetime, parameter.code")
    List<String> findActiveCodes(@Param("category") String category);
}
