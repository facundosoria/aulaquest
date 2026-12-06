package ar.edu.utn.frc.tup.p4.enginestub;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Store of the Engine stub. Temporary: it disappears together with the
 * rest of the {@code enginestub} package when the real Engine is
 * integrated.
 */
public interface StubEngineChallengeJpaRepository extends JpaRepository<StubEngineChallengeEntity, String> {
}
