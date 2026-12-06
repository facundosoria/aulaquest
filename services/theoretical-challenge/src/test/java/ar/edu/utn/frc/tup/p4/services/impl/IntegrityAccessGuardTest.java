package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.services.ContentAccessGuard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Pruebas de autorización del acceso docente a la revisión de integridad (HU115). */
@ExtendWith(MockitoExtension.class)
class IntegrityAccessGuardTest {
    private static final UUID EVALUATION_ID = UUID.randomUUID();
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();
    private static final UUID OTHER_ORGANIZATION_ID = UUID.randomUUID();
    private static final String TEACHER_ID = "profesor-115";
    @Mock private EvaluationRepository evaluations;
    @Mock private ContentAccessGuard access;

    @Test
    @DisplayName("HU115 CA autorización 200: el autor del contenido recupera su evaluación")
    void ownerCanReviewEvaluation() {
        final EvaluationEntity evaluation = EvaluationEntity.builder().id(EVALUATION_ID).build();
        when(evaluations.findByIdAndOrganizationId(EVALUATION_ID, ORGANIZATION_ID)).thenReturn(Optional.of(evaluation));
        assertThat(new IntegrityAccessGuard(evaluations, access).requireReviewable(
                ORGANIZATION_ID, EVALUATION_ID, TEACHER_ID, false))
                .isSameAs(evaluation);
    }

    @Test
    @DisplayName("HU115 CA autorización 404: evaluación ajena o inexistente queda oculta")
    void foreignOrMissingEvaluationIsNotFound() {
        when(evaluations.findByIdAndOrganizationId(EVALUATION_ID, OTHER_ORGANIZATION_ID))
                .thenReturn(Optional.empty());
        assertThatThrownBy(() -> new IntegrityAccessGuard(evaluations, access)
                .requireReviewable(OTHER_ORGANIZATION_ID, EVALUATION_ID, TEACHER_ID, false))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("HU115 CA autorización 200: ADMIN puede consultar una evaluación ajena")
    void adminCanReviewAnyEvaluation() {
        final EvaluationEntity evaluation = EvaluationEntity.builder().id(EVALUATION_ID).build();
        when(evaluations.findByIdAndOrganizationId(EVALUATION_ID, ORGANIZATION_ID)).thenReturn(Optional.of(evaluation));
        assertThat(new IntegrityAccessGuard(evaluations, access).requireReviewable(
                ORGANIZATION_ID, EVALUATION_ID, "admin", true))
                .isSameAs(evaluation);
        verify(evaluations).findByIdAndOrganizationId(EVALUATION_ID, ORGANIZATION_ID);
    }

    @Test
    @DisplayName("HU112/HU115: ADMIN cannot review an evaluation from another organization")
    void adminCannotReviewAnotherOrganization() {
        when(evaluations.findByIdAndOrganizationId(EVALUATION_ID, OTHER_ORGANIZATION_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> new IntegrityAccessGuard(evaluations, access).requireReviewable(
                OTHER_ORGANIZATION_ID, EVALUATION_ID, "admin", true))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
