package ar.edu.utn.frc.tup.p4.reporting.repositories.contracts;

import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.SourceContract;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/** Registry of the read contracts, one row per source theme (S8, HT01). */
@Repository
public interface SourceContractRepository extends JpaRepository<SourceContract, String> {

    /**
     * Every read contract in a stable order for the contracts screen.
     *
     * @return the contracts, empty when the registry holds none
     */
    List<SourceContract> findAllByOrderBySourceTeamAsc();
}
