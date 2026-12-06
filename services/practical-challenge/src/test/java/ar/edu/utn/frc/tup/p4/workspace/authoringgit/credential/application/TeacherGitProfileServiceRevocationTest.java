package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitBootstrapJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialActivityRecorder;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialGroupJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitProfileQueryDao;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Selector validation of the bulk revocation: a malformed explicit selection is
 * a 400 before any read or write, so the transaction has zero effects.
 */
class TeacherGitProfileServiceRevocationTest {

    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final String OWNER = "professor-1";

    private static final Instant NOW = Instant.parse("2026-11-01T12:00:00Z");

    private TeacherGitAuthorizationJpaRepository authorizations;

    private TeacherGitBootstrapJpaRepository bootstraps;

    private TeacherGitCredentialActivityRecorder activity;

    private TeacherGitProfileService service;

    @BeforeEach
    void setUp() {
        authorizations = mock(TeacherGitAuthorizationJpaRepository.class);
        bootstraps = mock(TeacherGitBootstrapJpaRepository.class);
        activity = mock(TeacherGitCredentialActivityRecorder.class);
        TeacherGitSerializableTransactions transactions = mock(TeacherGitSerializableTransactions.class);
        when(transactions.execute(any())).thenAnswer(invocation -> {
            Supplier<?> work = invocation.getArgument(0);
            return work.get();
        });
        OrganizationAccess organizationAccess = mock(OrganizationAccess.class);
        when(organizationAccess.currentPersonOrganization()).thenReturn(ORGANIZATION);
        TeacherGitProfileDependencies dependencies = new TeacherGitProfileDependencies(authorizations, bootstraps,
                mock(TeacherGitCredentialGroupJpaRepository.class), mock(PracticalChallengeJpaRepository.class),
                mock(TeacherGitProfileQueryDao.class));
        service = new TeacherGitProfileService(dependencies, activity, transactions, organizationAccess,
                mock(ChallengeAccessPolicy.class), mock(EngineStubDataResolver.class),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void aNullIdOfTheSelectedScopeIsAValidationErrorWithZeroEffects() {
        assertThatThrownBy(() -> service.revokeBulk(OWNER, "SELECTED", Arrays.asList((UUID) null), null))
                .isInstanceOf(TeacherGitProfileValidationException.class)
                .satisfies(thrown -> assertThat(((TeacherGitProfileValidationException) thrown).getField())
                        .isEqualTo("authorization_ids"));

        verifyNoInteractions(authorizations, bootstraps, activity);
    }

    @Test
    void aNullAmongValidIdsIsRejectedBeforeCountingOrRevokingAnything() {
        List<UUID> selected = Arrays.asList(UUID.randomUUID(), null);

        assertThatThrownBy(() -> service.revokeBulk(OWNER, "SELECTED", selected, null))
                .isInstanceOf(TeacherGitProfileValidationException.class);

        verify(authorizations, never()).countOwnedSelection(any(), any(), any());
        verify(authorizations, never()).findRevocableSelection(any(), any(), any());
        verify(authorizations, never()).saveAll(any());
        verify(bootstraps, never()).cancelPending(any(), any(), any(), any());
        verifyNoInteractions(activity);
    }
}
