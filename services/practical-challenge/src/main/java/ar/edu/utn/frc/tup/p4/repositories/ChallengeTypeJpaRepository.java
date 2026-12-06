package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * JPA repository of {@link ChallengeTypeEntity}.
 */
public interface ChallengeTypeJpaRepository extends JpaRepository<ChallengeTypeEntity, String> {
}
