package ar.edu.utn.frc.tup.p4.reporting.services.contracts;

import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.ReadContractResponseDto;

import java.util.List;

/** Read side of the read contracts registry (S8, HT01). */
public interface ReadContractService {

    /**
     * Lists every registered read contract with its live ingestion state.
     *
     * @return one entry per registered theme sorted by team, empty when the
     *   registry holds none
     */
    List<ReadContractResponseDto> findAll();
}
