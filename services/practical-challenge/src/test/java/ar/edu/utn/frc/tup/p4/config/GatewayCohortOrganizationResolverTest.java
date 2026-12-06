package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Resolution order of the cohort organization sent to Courses as {@code organization_id}. */
class GatewayCohortOrganizationResolverTest {

    private static final String COHORT = "0582f9e9-7986-4d70-997e-413249681d8b";
    private static final UUID TEST_ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final UUID PERSON_ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID STORED_ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-000000000003");

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void usesTheGatewayOrganizationOfAPersonRequest() {
        bind("user", PERSON_ORGANIZATION.toString());

        assertThat(resolver().organizationOf(COHORT)).isEqualTo(PERSON_ORGANIZATION);
        verifyNoInteractions(jdbc);
    }

    @Test
    void usesTheStoredChallengeOrganizationOutsideAPersonRequest() {
        when(jdbc.queryForList(contains("practical_challenges"), eq(UUID.class), eq(COHORT)))
                .thenReturn(List.of(STORED_ORGANIZATION));

        assertThat(resolver().organizationOf(COHORT)).isEqualTo(STORED_ORGANIZATION);
    }

    @Test
    void fallsBackToTheStoredAttemptOrganizationForAServicePrincipal() {
        bind("service", null);
        when(jdbc.queryForList(contains("practical_challenges"), eq(UUID.class), anyString())).thenReturn(List.of());
        when(jdbc.queryForList(contains("attempts"), eq(UUID.class), eq(COHORT)))
                .thenReturn(List.of(STORED_ORGANIZATION));

        assertThat(resolver().organizationOf(COHORT)).isEqualTo(STORED_ORGANIZATION);
    }

    @Test
    void rejectsLocallyAmbiguousChallengeOwnership() {
        when(jdbc.queryForList(contains("practical_challenges"), eq(UUID.class), eq(COHORT)))
                .thenReturn(List.of(STORED_ORGANIZATION, PERSON_ORGANIZATION));

        assertThatThrownBy(() -> resolver().organizationOf(COHORT))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void rejectsLocallyAmbiguousAttemptOwnershipWithoutChoosingOne() {
        when(jdbc.queryForList(contains("practical_challenges"), eq(UUID.class), anyString())).thenReturn(List.of());
        when(jdbc.queryForList(contains("attempts"), eq(UUID.class), eq(COHORT)))
                .thenReturn(List.of(STORED_ORGANIZATION, PERSON_ORGANIZATION));

        assertThatThrownBy(() -> resolver().organizationOf(COHORT))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void rejectsTheCohortWhenNoOrganizationCanBeResolved() {
        when(jdbc.queryForList(anyString(), eq(UUID.class), anyString())).thenReturn(List.of());

        assertThatThrownBy(() -> resolver().organizationOf(COHORT))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void rejectsAPersonRequestWithoutOrganizationInsteadOfUsingStoredCohortOwnership() {
        bind("user", null);

        assertThatThrownBy(() -> resolver().organizationOf(COHORT))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void appendsTheOrganizationQueryParameterToAPathTemplate() {
        assertThat(CohortOrganizationResolver.withOrganization("/api/course/course-cohorts/{id}/git", TEST_ORGANIZATION))
                .isEqualTo("/api/course/course-cohorts/{id}/git?organization_id=" + TEST_ORGANIZATION);
        assertThatThrownBy(() -> CohortOrganizationResolver.withOrganization(
                "/api/course/course-cohorts/{id}", null))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private GatewayCohortOrganizationResolver resolver() {
        return new GatewayCohortOrganizationResolver(new AuthzProperties(), jdbc);
    }

    private static void bind(String principalType, String organizationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", principalType);
        if (organizationId != null) {
            request.addHeader("X-Organization-Id", organizationId);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
}
