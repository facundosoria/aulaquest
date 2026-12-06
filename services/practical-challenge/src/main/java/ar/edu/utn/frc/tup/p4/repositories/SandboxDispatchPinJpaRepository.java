package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.SandboxDispatchPinEntity;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * JPA repository for {@link SandboxDispatchPinEntity}, keyed by attempt id.
 */
public interface SandboxDispatchPinJpaRepository extends JpaRepository<SandboxDispatchPinEntity, String> {
}
