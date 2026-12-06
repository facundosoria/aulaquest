package ar.edu.utn.frc.tup.p4.reporting.repositories.contracts;

import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractMechanism;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.ContractStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.contracts.SourceContract;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Checks the read contracts registry mapping (S8, HT01). The V14 seed only runs
 * on PostgreSQL and is covered in SourceContractMigrationIntegrationTest.
 */
@Tag("integration")
@DataJpaTest
class SourceContractRepositoryTest {

    @Autowired
    private SourceContractRepository repository;

    private static SourceContract contract(String team, ContractMechanism mechanism, String topic) {
        SourceContract contract = new SourceContract();
        contract.setSourceTeam(team);
        contract.setSourceName("Theme " + team);
        contract.setTopic(topic);
        contract.setMechanism(mechanism);
        contract.setContractStatus(ContractStatus.PENDING);
        return contract;
    }

    @Test
    @DisplayName("A contract keeps its enums as text and its optional columns as null")
    void saveAndFlush_contract_roundTripsEnumsAndNullableColumns() {
        // GIVEN
        repository.saveAndFlush(contract("T04", ContractMechanism.NONE, null));

        // WHEN
        SourceContract reloaded = repository.findById("T04").orElseThrow();

        // THEN
        assertEquals(ContractMechanism.NONE, reloaded.getMechanism());
        assertEquals(ContractStatus.PENDING, reloaded.getContractStatus());
        assertNull(reloaded.getTopic());
        assertNull(reloaded.getEventTypes());
        assertNull(reloaded.getContractVersion());
    }

    @Test
    @DisplayName("The contracts screen receives the themes sorted by code")
    void findAllByOrderBySourceTeamAsc_severalThemes_returnsSortedByTeam() {
        // GIVEN
        repository.saveAndFlush(contract("T10", ContractMechanism.KAFKA, "roadmap.events"));
        repository.saveAndFlush(contract("T02", ContractMechanism.KAFKA, "courses.lifecycle"));
        repository.saveAndFlush(contract("T08", ContractMechanism.KAFKA_REST, "economy.transactions"));

        // WHEN
        List<SourceContract> contracts = repository.findAllByOrderBySourceTeamAsc();

        // THEN
        assertEquals(List.of("T02", "T08", "T10"), contracts.stream().map(SourceContract::getSourceTeam).toList());
    }
}
