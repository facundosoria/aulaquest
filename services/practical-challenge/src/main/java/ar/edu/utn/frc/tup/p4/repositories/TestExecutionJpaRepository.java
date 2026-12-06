package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.TestExecutionEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * JPA repository for {@link TestExecutionEntity}.
 */
public interface TestExecutionJpaRepository extends JpaRepository<TestExecutionEntity, UUID> {

    /**
     * Lists the test results of an execution.
     * @param executionId the execution's identifier
     * @return the execution's test results
     */
    List<TestExecutionEntity> findAllByExecutionId(UUID executionId);
}
