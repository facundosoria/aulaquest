package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.DecisionLogger;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.authz.ResourceOrgGuard;
import ar.edu.utn.frc.tup.p4.authz.SupportGrantPermissionChecker;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrganizationAccessTest {

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final UUID ORGANIZATION_B = UUID.fromString("00000000-0000-4000-8000-000000000002");

    private static final UUID USER_ID = UUID.fromString("10000000-0000-4000-8000-000000000001");

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void readsTheServiceOrganizationOnlyFromAServiceWithAValidOrganization() {
        bindService(ORGANIZATION_B);
        assertThat(access(true).currentServiceOrganization()).isEqualTo(ORGANIZATION_B);

        bindPerson(TEST_ORGANIZATION_ID);
        assertThatThrownBy(() -> access(true).currentServiceOrganization())
                .isInstanceOf(ResourceNotFoundException.class);

        MockHttpServletRequest malformed = new MockHttpServletRequest();
        malformed.addHeader("X-Principal-Type", "service");
        malformed.addHeader(IdentityHeaders.ORGANIZATION_ID, "not-a-uuid");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(malformed));
        assertThatThrownBy(() -> access(true).currentServiceOrganization())
                .isInstanceOf(ResourceNotFoundException.class);

        RequestContextHolder.resetRequestAttributes();
        assertThatThrownBy(() -> access(true).currentServiceOrganization())
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void capturesOrganizationFromTrustedPersonHeaders() {
        bindPerson(TEST_ORGANIZATION_ID);

        assertThat(access(true).organizationForNewChallenge()).isEqualTo(TEST_ORGANIZATION_ID);
    }

    @Test
    void rejectsChallengeCreationWhenOrganizationHeaderIsMissingInEveryMode() {
        bindPersonWithoutOrganization();

        assertThatThrownBy(() -> access(false).organizationForNewChallenge())
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> access(true).organizationForNewChallenge())
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private void bindPersonWithoutOrganization() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", USER_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @Test
    void returnsNotFoundForChallengesAndAttemptsOwnedByAnotherOrganization() {
        bindPerson(TEST_ORGANIZATION_ID);
        OrganizationAccess organizationAccess = access(true);
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id("challenge-1")
                .organizationId(ORGANIZATION_B)
                .build();
        AttemptEntity attempt = AttemptEntity.builder()
                .id("attempt-1")
                .organizationId(ORGANIZATION_B)
                .build();

        assertThatThrownBy(() -> organizationAccess.requireChallenge(challenge))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> organizationAccess.requireAttempt(attempt))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void serviceCallerMustMatchThePersistedChallengeAndAttemptOrganization() {
        bindService(TEST_ORGANIZATION_ID);
        OrganizationAccess organizationAccess = access(true);
        PracticalChallengeEntity ownedChallenge = PracticalChallengeEntity.builder()
                .id("owned-challenge")
                .organizationId(TEST_ORGANIZATION_ID)
                .build();
        PracticalChallengeEntity foreignChallenge = PracticalChallengeEntity.builder()
                .id("foreign-challenge")
                .organizationId(ORGANIZATION_B)
                .build();
        AttemptEntity ownedAttempt = AttemptEntity.builder()
                .id("owned-attempt")
                .organizationId(TEST_ORGANIZATION_ID)
                .build();
        AttemptEntity foreignAttempt = AttemptEntity.builder()
                .id("foreign-attempt")
                .organizationId(ORGANIZATION_B)
                .build();

        organizationAccess.requireChallenge(ownedChallenge);
        organizationAccess.requireAttempt(ownedAttempt);
        assertThatThrownBy(() -> organizationAccess.requireChallenge(foreignChallenge))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> organizationAccess.requireAttempt(foreignAttempt))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void nonPersonNonServicePrincipalCannotUseChallengeAccessAsAnOrganizationBypass() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "assessment");
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, TEST_ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id("challenge-1")
                .organizationId(TEST_ORGANIZATION_ID)
                .build();

        assertThatThrownBy(() -> access(true).requireChallenge(challenge))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void organizationGuardAlwaysConcealsForeignChallenges() {
        bindPerson(TEST_ORGANIZATION_ID);
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id("challenge-1")
                .organizationId(ORGANIZATION_B)
                .build();

        assertThatThrownBy(() -> access(false).requireChallenge(challenge))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void mapsMissingResourcesToTheSharedNotFoundInEveryConfiguration() {
        RuntimeException legacyNotFound = new IllegalArgumentException("legacy not found");

        assertThat(access(false).missingResource(legacyNotFound)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(access(true).missingResource(legacyNotFound)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void legacyShadowConfigurationCannotDisableOrganizationIsolation() {
        bindPerson(TEST_ORGANIZATION_ID);
        AuthzProperties authzProperties = new AuthzProperties();
        ResourceOrgGuard guard = new ResourceOrgGuard(authzProperties,
                SupportGrantPermissionChecker.denyAll(), new DecisionLogger());
        OrganizationAccess shadow = new OrganizationAccess(guard, authzProperties,
                new OrganizationProperties(MultiOrgMode.SHADOW));
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id("challenge-1")
                .organizationId(ORGANIZATION_B)
                .build();

        assertThatThrownBy(() -> shadow.requireChallenge(challenge)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(shadow.isMultiOrgMode()).isTrue();
    }

    private OrganizationAccess access(boolean multiOrgMode) {
        AuthzProperties authzProperties = new AuthzProperties();
        ResourceOrgGuard guard = new ResourceOrgGuard(authzProperties,
                SupportGrantPermissionChecker.denyAll(), new DecisionLogger());
        return new OrganizationAccess(guard, authzProperties, new OrganizationProperties(
                multiOrgMode ? MultiOrgMode.ON : MultiOrgMode.OFF));
    }

    private void bindPerson(UUID organizationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", USER_ID.toString());
        request.addHeader("X-Organization-Id", organizationId.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private void bindService(UUID organizationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "service");
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, organizationId.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
}
