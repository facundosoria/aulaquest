package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * JPA repository of {@link ProfileEntity}.
 */
public interface ProfileJpaRepository extends JpaRepository<ProfileEntity, String> {
}
