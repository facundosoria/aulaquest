package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** Internal immutable bindings, never a public conversation history. */
public interface AttemptTemplateBindingJpaRepository extends JpaRepository<AttemptTemplateBindingEntity, String> {
}
