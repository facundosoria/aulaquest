package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU112 CA2 - The organization guard: the resource of another organization fails with the very same 404 message
 * as a missing one, the resource of the caller passes, and a missing row is left to the service.
 */
class OrganizationGuardTest {

    private final ContentRepository contents = mock(ContentRepository.class);
    private final DraftAttemptRepository drafts = mock(DraftAttemptRepository.class);
    private final ManualCorrectionRepository corrections = mock(ManualCorrectionRepository.class);
    private final EvaluationRepository evaluations = mock(EvaluationRepository.class);
    private final OrganizationGuard guard = new OrganizationGuard(contents, drafts, corrections, evaluations);

    private final GatewayPrincipal primaryPerson = new GatewayPrincipal("user", UUID.randomUUID().toString(),
            TestOrganizations.PRIMARY);

    @Test
    @DisplayName("HU112 CA2: una correccion de otra organizacion da el 404 de una correccion inexistente")
    void aCorrectionOfAnotherOrganizationIsNotFound() {
        final UUID correction = UUID.randomUUID();
        when(corrections.findOrganizationIdById(correction)).thenReturn(Optional.of(TestOrganizations.OTHER));

        assertThatThrownBy(() -> guard.requireCorrection(primaryPerson, correction))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ex.getReason()).isEqualTo(OrganizationGuard.NO_CORRECTION);
                });
    }

    @Test
    @DisplayName("HU112: una correccion propia, o una que no existe (la responde el servicio), pasa el guard")
    void ownOrMissingCorrectionsPass() {
        final UUID own = UUID.randomUUID();
        when(corrections.findOrganizationIdById(own)).thenReturn(Optional.of(TestOrganizations.PRIMARY));

        assertThatCode(() -> guard.requireCorrection(primaryPerson, own)).doesNotThrowAnyException();
        assertThatCode(() -> guard.requireCorrection(primaryPerson, UUID.randomUUID())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("HU112 CA4: una persona sin organizacion recibe el 404 generico, sin organizacion predeterminada")
    void aPersonWithoutOrganizationIsNotFound() {
        final GatewayPrincipal platform = new GatewayPrincipal("user", UUID.randomUUID().toString(), null);

        assertThatThrownBy(() -> guard.requireContent(platform, UUID.randomUUID()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getReason()).isEqualTo(OrganizationGuard.NO_CONTEXT));
        verifyNoInteractions(contents);
    }

    @Test
    @DisplayName("HU112: una organización afirmada en query se compara con el contexto")
    void theEngineMustAssertItsOrganization() {
        final UUID attempt = UUID.randomUUID();
        when(drafts.findOrganizationIdByDeliveryId(attempt)).thenReturn(Optional.of(TestOrganizations.PRIMARY));

        assertThatThrownBy(() -> guard.requireAssertedAttempt(null, attempt))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getReason()).isEqualTo(OrganizationGuard.NO_ATTEMPT));
        verifyNoInteractions(drafts);

        assertThatCode(() -> guard.requireAssertedAttempt(TestOrganizations.PRIMARY, attempt)).doesNotThrowAnyException();
        assertThatThrownBy(() -> guard.requireAssertedAttempt(TestOrganizations.OTHER, attempt))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getReason()).isEqualTo(OrganizationGuard.NO_ATTEMPT));
    }

    @Test
    @DisplayName("P8: organization_id es opcional y solo compara el contexto")
    void organizationQueryOnlyComparesTheContext() {
        assertThat(guard.requireOrganization(primaryPerson, null, OrganizationGuard.NO_ATTEMPT))
                .isEqualTo(TestOrganizations.PRIMARY);
        assertThat(guard.requireOrganization(primaryPerson, TestOrganizations.PRIMARY_HEADER,
                OrganizationGuard.NO_ATTEMPT)).isEqualTo(TestOrganizations.PRIMARY);
        assertThatThrownBy(() -> guard.requireOrganization(primaryPerson, "bad", OrganizationGuard.NO_ATTEMPT))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> guard.requireOrganization(primaryPerson, TestOrganizations.OTHER_HEADER,
                OrganizationGuard.NO_ATTEMPT))
                .isInstanceOfSatisfying(OrganizationContextException.class,
                ex -> assertThat(ex.type()).isEqualTo(OrganizationContextException.TYPE_PREFIX
                                + OrganizationContextException.MISMATCH));
    }

    @Test
    @DisplayName("P8: un servicio sin contexto recibe organization-required")
    void aServiceWithoutAnOrganizationIsRejected() {
        final GatewayPrincipal service = new GatewayPrincipal("service", "engine-challenge-service", null);

        assertThatThrownBy(() -> guard.requireOrganization(service, null, OrganizationGuard.NO_ATTEMPT))
                .isInstanceOfSatisfying(OrganizationContextException.class,
                        ex -> assertThat(ex.type()).isEqualTo(OrganizationContextException.TYPE_PREFIX
                                + OrganizationContextException.REQUIRED));
        verifyNoInteractions(contents);
    }
}
