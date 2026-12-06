package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.ContentOwnerType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * F-01: la invariante entre la propiedad de un contenido y la cohorte del desafio que sirve.
 */
class ContentOwnershipTest {

    @Test
    @DisplayName("F-01: un contenido de la cohorte A no puede servir un desafio de la cohorte B")
    void cohortOwnedContentOfAnotherChallengeCohortIsRejected() {
        final UUID owner = UUID.randomUUID();
        final UUID challengeCohort = UUID.randomUUID();

        assertThatThrownBy(() -> ContentOwnership.requireSameCohort(ContentOwnerType.COHORT, owner, challengeCohort))
                .isInstanceOfSatisfying(TheoryException.class, ex -> {
                    assertThat(ex.code()).isEqualTo(TheoryErrorCode.THEORY_CONTENT_COURSE_COHORT_MISMATCH);
                    assertThat(ex.getReason()).isEqualTo(ContentOwnership.COHORT_MISMATCH);
                });
    }

    @Test
    @DisplayName("F-01: la cohorte duena y la cohorte del desafio iguales pasan la invariante")
    void theSameCohortIsAccepted() {
        final UUID cohort = UUID.randomUUID();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "autor",
                Instant.now());
        content.assignOwnership(cohort, UUID.randomUUID().toString());

        assertThatCode(() -> ContentOwnership.requireSameCohort(content, cohort)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("F-01: una fila legacy sin dueno y un contenido TEACHER no rompen la invariante")
    void legacyAndTeacherRowsAreAccepted() {
        final ContentEntity legacy = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "autor",
                Instant.now());
        final ContentEntity teacher = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "autor",
                Instant.now());
        teacher.assignOwnership(null, UUID.randomUUID().toString());

        assertThatCode(() -> ContentOwnership.requireSameCohort(legacy, UUID.randomUUID()))
                .doesNotThrowAnyException();
        assertThatCode(() -> ContentOwnership.requireSameCohort(teacher, UUID.randomUUID()))
                .doesNotThrowAnyException();
    }
}
