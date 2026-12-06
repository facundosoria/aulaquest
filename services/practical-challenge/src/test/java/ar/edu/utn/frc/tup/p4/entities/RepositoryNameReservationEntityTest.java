package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.entities.RepositoryNameReservationEntity.Kind;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RepositoryNameReservationEntityTest {

    @Test
    void createsATemplateReservationWithItsImmutableSeeds() {
        RepositoryNameReservationEntity reservation = RepositoryNameReservationEntity.template(
                "suma-prof", "challenge-1", "suma de enteros", "prof");

        assertThat(reservation.getCanonicalRepositoryName()).isEqualTo("suma-prof");
        assertThat(reservation.getRepositoryName()).isEqualTo("suma-prof");
        assertThat(reservation.getKind()).isEqualTo(Kind.TEMPLATE);
        assertThat(reservation.getOwnerId()).isEqualTo("challenge-1");
        assertThat(reservation.getPracticalChallengeId()).isEqualTo("challenge-1");
        assertThat(reservation.getTitleSeed()).isEqualTo("suma de enteros");
        assertThat(reservation.getUsernameSeed()).isEqualTo("prof");
        assertThat(reservation.getAcademicOrdinal()).isNull();
        assertThat(reservation.getStudentId()).isNull();
        assertThat(reservation.getCreatedAt()).isNotNull();
    }

    @Test
    void createsAnAttemptReservationPreservingTheDisplayName() {
        RepositoryNameReservationEntity reservation = RepositoryNameReservationEntity.attempt(
                "suma-AbC-2", "attempt-1", "challenge-1", "student-1", 2);

        assertThat(reservation.getCanonicalRepositoryName()).isEqualTo("suma-abc-2");
        assertThat(reservation.getRepositoryName()).isEqualTo("suma-AbC-2");
        assertThat(reservation.getKind()).isEqualTo(Kind.ATTEMPT);
        assertThat(reservation.getOwnerId()).isEqualTo("attempt-1");
        assertThat(reservation.getStudentId()).isEqualTo("student-1");
        assertThat(reservation.getAcademicOrdinal()).isEqualTo(2);
        assertThat(reservation.getTitleSeed()).isNull();
        assertThat(reservation.getUsernameSeed()).isNull();
    }

    @Test
    void rejectsMissingTrustedIdentifiers() {
        assertThatThrownBy(() -> RepositoryNameReservationEntity.template("name", " ", "title", "prof"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RepositoryNameReservationEntity.template("name", "challenge", null, "prof"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RepositoryNameReservationEntity.attempt("name", "attempt", "challenge", "", 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void canonicalizesOnlyTheUniqueKey() {
        assertThat(RepositoryNameReservationEntity.canonical("Suma-ABC"))
                .isEqualTo("suma-abc");
    }
}
