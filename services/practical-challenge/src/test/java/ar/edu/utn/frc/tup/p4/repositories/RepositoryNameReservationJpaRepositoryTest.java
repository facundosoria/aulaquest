package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.RepositoryNameReservationEntity;
import ar.edu.utn.frc.tup.p4.entities.RepositoryNameReservationEntity.Kind;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
class RepositoryNameReservationJpaRepositoryTest {

    @Autowired
    private RepositoryNameReservationJpaRepository reservations;

    @Test
    void findsReservationsByKindAndOwnerAndByCanonicalName() {
        reservations.saveAndFlush(RepositoryNameReservationEntity.template(
                "suma-prof", "challenge-1", "suma", "prof"));

        assertThat(reservations.findByKindAndOwnerId(Kind.TEMPLATE, "challenge-1"))
                .get()
                .extracting(RepositoryNameReservationEntity::getRepositoryName)
                .isEqualTo("suma-prof");
        assertThat(reservations.existsByCanonicalRepositoryName("suma-prof")).isTrue();
        assertThat(reservations.existsByCanonicalRepositoryName("other")).isFalse();
    }

    @Test
    void protectsTheSharedNamespaceAgainstDifferentCasing() {
        reservations.saveAndFlush(RepositoryNameReservationEntity.attempt(
                "suma-AbC-1", "attempt-1", "challenge-1", "student-1", 1));

        assertThatThrownBy(() -> reservations.saveAndFlush(RepositoryNameReservationEntity.template(
                "SUMA-ABC-1", "challenge-2", "suma", "prof")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void readsTheHighestOrdinalPerStudentAndChallenge() {
        reservations.saveAndFlush(RepositoryNameReservationEntity.attempt(
                "suma-a-1", "attempt-1", "challenge-1", "student-1", 1));
        reservations.saveAndFlush(RepositoryNameReservationEntity.attempt(
                "suma-a-3", "attempt-2", "challenge-1", "student-1", 3));
        reservations.saveAndFlush(RepositoryNameReservationEntity.attempt(
                "suma-b-1", "attempt-3", "challenge-2", "student-1", 1));

        assertThat(reservations.findMaxAcademicOrdinal(Kind.ATTEMPT, "challenge-1", "student-1"))
                .isEqualTo(3);
        assertThat(reservations.findMaxAcademicOrdinal(Kind.ATTEMPT, "challenge-1", "student-2"))
                .isNull();
    }
}
