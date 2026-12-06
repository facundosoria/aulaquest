package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * JPA repository of {@link LanguageEntity}.
 */
public interface LanguageJpaRepository extends JpaRepository<LanguageEntity, String> {
}
