package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.controller.ChallengeController;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeListQuery;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAttemptQueries;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAuthoringParameters;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeEditing;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengePreview;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeReads;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCreateRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeAttemptPageResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.AuthoringParametersResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCatalogLookupRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCatalogLookupResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCatalogResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeListResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeOpeningResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeStatusChangeRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeUpdateRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeVersionResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAuthoringEligibilityException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class ChallengeControllerTest {

    private static final UUID USER_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID CHALLENGE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private final ChallengeLifecycle lifecycle = mock(ChallengeLifecycle.class);
    private final ChallengeEditing editing = mock(ChallengeEditing.class);
    private final ChallengeAttemptQueries attempts = mock(ChallengeAttemptQueries.class);
    private final ChallengeReads reads = mock(ChallengeReads.class);
    private final ChallengeAuthoringParameters parameters = mock(ChallengeAuthoringParameters.class);
    private final ChallengePreview preview = mock(ChallengePreview.class);
    private ChallengeController controller;

    @BeforeEach
    void setUp() {
        controller = new ChallengeController(lifecycle, editing, attempts, reads, preview, parameters);
    }

    @Test
    void listUsesAuthorAndAllFiltersForProfessor() {
        Authentication authentication = authentication(USER_ID, "ROLE_PROFESSOR");
        ChallengeListQuery query = new ChallengeListQuery(true, "Sorting", true, false, null);
        ChallengeListResponse response = mock(ChallengeListResponse.class);
        when(reads.list(eq(USER_ID), eq(ChallengeStatus.DRAFT), eq(ChallengeType.PRACTICAL),
                eq(ChallengeDifficulty.ADVANCED), eq(query), eq(PageRequest.of(2, 25)),
                eq(new CurrentUser(USER_ID, false, TestOrganizations.TEST_ORGANIZATION)))).thenReturn(response);

        assertThat(controller.list(ChallengeStatus.DRAFT, ChallengeType.PRACTICAL, ChallengeDifficulty.ADVANCED,
                query, 2, 25, authentication)).isSameAs(response);

        verify(reads).list(USER_ID, ChallengeStatus.DRAFT, ChallengeType.PRACTICAL,
                ChallengeDifficulty.ADVANCED, query, PageRequest.of(2, 25),
                new CurrentUser(USER_ID, false, TestOrganizations.TEST_ORGANIZATION));
    }

    @Test
    void listAllowsPublishedAcrossAuthorsAndAdminAcrossAllStatuses() {
        Authentication professor = authentication(USER_ID, "ROLE_PROFESSOR");
        Authentication admin = authentication(USER_ID, "ROLE_ADMIN");
        ChallengeListQuery query = new ChallengeListQuery(false, null, false, null, null);
        PageRequest page = PageRequest.of(0, 10);
        when(reads.list(eq(null), eq(ChallengeStatus.PUBLISHED), any(), any(), eq(query),
                eq(page), eq(new CurrentUser(USER_ID, false, TestOrganizations.TEST_ORGANIZATION))))
                .thenReturn(mock(ChallengeListResponse.class));
        when(reads.list(eq(null), eq(ChallengeStatus.ARCHIVED), any(), any(), eq(query),
                eq(page), eq(new CurrentUser(USER_ID, true, TestOrganizations.TEST_ORGANIZATION))))
                .thenReturn(mock(ChallengeListResponse.class));

        controller.list(ChallengeStatus.PUBLISHED, null, null, query, 0, 10, professor);
        controller.list(ChallengeStatus.ARCHIVED, null, null, query, 0, 10, admin);

        verify(reads).list(null, ChallengeStatus.PUBLISHED, null, null, query, page,
                new CurrentUser(USER_ID, false, TestOrganizations.TEST_ORGANIZATION));
        verify(reads).list(null, ChallengeStatus.ARCHIVED, null, null, query, page,
                new CurrentUser(USER_ID, true, TestOrganizations.TEST_ORGANIZATION));
    }

    @Test
    void scopedCallerUsesPublishedServiceCatalogAndIgnoresRefinements() {
        Authentication service = new UsernamePasswordAuthenticationToken(USER_ID.toString(), "token",
                List.of(new SimpleGrantedAuthority("challenges.catalog.read")));
        ChallengeListQuery query = new ChallengeListQuery(true, "ignored", true, false, null);
        ChallengeListResponse response = mock(ChallengeListResponse.class);
        when(reads.serviceCatalog(ChallengeStatus.PUBLISHED, ChallengeType.THEORETICAL,
                ChallengeDifficulty.BASIC, PageRequest.of(1, 10))).thenReturn(response);

        assertThat(controller.list(ChallengeStatus.PUBLISHED, ChallengeType.THEORETICAL, ChallengeDifficulty.BASIC,
                query, 1, 10, service)).isSameAs(response);

        verify(reads).serviceCatalog(ChallengeStatus.PUBLISHED, ChallengeType.THEORETICAL,
                ChallengeDifficulty.BASIC, PageRequest.of(1, 10));
    }

    @Test
    void catalogLookupDelegatesTheRequestedIdsToTheReads() {
        ChallengeCatalogLookupResponse response = new ChallengeCatalogLookupResponse(List.of(
                new ChallengeCatalogLookupResponse.Item(CHALLENGE_ID, ChallengeStatus.PUBLISHED, null)));
        when(reads.catalogLookup(List.of(CHALLENGE_ID.toString()))).thenReturn(response);

        assertThat(controller.catalogLookup(new ChallengeCatalogLookupRequest(List.of(CHALLENGE_ID.toString()))))
                .isSameAs(response);
    }

    @Test
    void listByCourseCohortUsesCanonicalIdAndRejectsAnythingElse() {
        Authentication professor = authentication(USER_ID, "ROLE_PROFESSOR");
        String cohort = "0f6e2a4b-1c2d-4e5f-8a9b-0c1d2e3f4a5b";
        ChallengeListQuery query = new ChallengeListQuery(false, null, false, null, cohort.toUpperCase());
        ChallengeListResponse response = mock(ChallengeListResponse.class);
        when(reads.listForCohort(eq(cohort), eq(ChallengeStatus.DRAFT), eq(null), eq(null), eq(query),
                eq(PageRequest.of(0, 10)), eq(new CurrentUser(USER_ID, false, TestOrganizations.TEST_ORGANIZATION))))
                .thenReturn(response);

        assertThat(controller.list(ChallengeStatus.DRAFT, null, null, query, 0, 10, professor)).isSameAs(response);
        assertThatThrownBy(() -> controller.list(null, null, null,
                new ChallengeListQuery(false, null, false, null, "not-a-uuid"), 0, 10, professor))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void listRejectsInvalidPageSizeAndOverlongSearch() {
        Authentication professor = authentication(USER_ID, "ROLE_PROFESSOR");
        ChallengeListQuery query = new ChallengeListQuery(false, null, false, null, null);

        assertThatThrownBy(() -> controller.list(null, null, null, query, -1, 10, professor))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> controller.list(null, null, null, query, 0, 0, professor))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> controller.list(null, null, null, query, 0, 101, professor))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> controller.list(null, null, null,
                new ChallengeListQuery(false, "x".repeat(101), false, null, null), 0, 10, professor))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void authoringEndpointsForwardIdentityAndReturnCreatedForNewDraft() {
        Authentication professor = authentication(USER_ID, "ROLE_PROFESSOR");
        ChallengeCreateRequest create = mock(ChallengeCreateRequest.class);
        ChallengeResponse response = mock(ChallengeResponse.class);
        when(lifecycle.create(create, new CurrentUser(USER_ID, false, TestOrganizations.TEST_ORGANIZATION), null)).thenReturn(response);

        assertThat(controller.create(create, null, professor).getStatusCode().value()).isEqualTo(201);
        assertThat(controller.create(create, null, professor).getBody()).isSameAs(response);

        ChallengeStatusChangeRequest statusRequest = mock(ChallengeStatusChangeRequest.class);
        when(statusRequest.status()).thenReturn("PUBLISHED");
        when(statusRequest.opening()).thenReturn("NOW");
        when(lifecycle.status(CHALLENGE_ID, "PUBLISHED", "NOW", new CurrentUser(USER_ID, false, TestOrganizations.TEST_ORGANIZATION)))
                .thenReturn(response);
        assertThat(controller.status(CHALLENGE_ID, statusRequest, professor)).isSameAs(response);

        ChallengeUpdateRequest update = mock(ChallengeUpdateRequest.class);
        when(editing.update(eq(CHALLENGE_ID), eq(update), any())).thenReturn(response);
        assertThat(controller.edit(CHALLENGE_ID, update, professor)).isSameAs(response);
    }

    @Test
    void createPropagatesPracticalAuthoringRejectionForTheAuthenticatedAuthor() {
        Authentication professor = authentication(USER_ID, "ROLE_PROFESSOR");
        ChallengeCreateRequest create = mock(ChallengeCreateRequest.class);
        PracticalAuthoringEligibilityException rejection =
                PracticalAuthoringEligibilityException.gitNotConfigured();
        when(lifecycle.create(create, new CurrentUser(USER_ID, false, TestOrganizations.TEST_ORGANIZATION), null)).thenThrow(rejection);

        assertThatThrownBy(() -> controller.create(create, null, professor)).isSameAs(rejection);
    }

    @Test
    void readEndpointsForwardFiltersAndCallerIdentity() {
        Authentication professor = authentication(USER_ID, "ROLE_PROFESSOR");
        ChallengeCatalogResponse catalog = mock(ChallengeCatalogResponse.class);
        when(reads.catalog(eq(CHALLENGE_ID), any(CurrentUser.class))).thenReturn(catalog);
        assertThat(controller.catalog(CHALLENGE_ID, professor)).isSameAs(catalog);

        AttemptStatus status = AttemptStatus.COMPLETED;
        ChallengeAttemptPageResponse attemptRows = mock(ChallengeAttemptPageResponse.class);
        when(attempts.listByChallenge(eq(CHALLENGE_ID), eq(status), eq(PageRequest.of(2, 15)), any(CurrentUser.class)))
                .thenReturn(attemptRows);
        assertThat(controller.attempts(CHALLENGE_ID, status, 2, 15, professor)).isSameAs(attemptRows);

        AuthoringParametersResponse authoring = mock(AuthoringParametersResponse.class);
        when(parameters.read()).thenReturn(authoring);
        assertThat(controller.authoringParameters()).isSameAs(authoring);

        List<ChallengeVersionResponse> history = List.of(mock(ChallengeVersionResponse.class));
        when(reads.history(eq(CHALLENGE_ID), eq(new CurrentUser(USER_ID, false, TestOrganizations.TEST_ORGANIZATION)))).thenReturn(history);
        assertThat(controller.history(CHALLENGE_ID, professor)).isSameAs(history);

        ChallengeOpeningResponse opening = mock(ChallengeOpeningResponse.class);
        when(reads.opening(CHALLENGE_ID, new CurrentUser(USER_ID, false, TestOrganizations.TEST_ORGANIZATION))).thenReturn(opening);
        assertThat(controller.opening(CHALLENGE_ID, professor)).isSameAs(opening);

        ChallengeVersionResponse version = mock(ChallengeVersionResponse.class);
        when(reads.version(CHALLENGE_ID, 3, new CurrentUser(USER_ID, false, TestOrganizations.TEST_ORGANIZATION))).thenReturn(version);
        assertThat(controller.version(CHALLENGE_ID, 3, professor)).isSameAs(version);
    }

    @Test
    void attemptsUseTheDefaultPageOfTwentyNewestFirst() {
        Authentication professor = authentication(USER_ID, "ROLE_PROFESSOR");
        ChallengeAttemptPageResponse rows = mock(ChallengeAttemptPageResponse.class);
        when(attempts.listByChallenge(eq(CHALLENGE_ID), eq(null), eq(PageRequest.of(0, 20)), any(CurrentUser.class)))
                .thenReturn(rows);

        assertThat(controller.attempts(CHALLENGE_ID, null, 0, 20, professor)).isSameAs(rows);
    }

    @Test
    void attemptsAcceptTheSmallestAndTheLargestPageSize() {
        Authentication professor = authentication(USER_ID, "ROLE_PROFESSOR");

        controller.attempts(CHALLENGE_ID, null, 0, 1, professor);
        controller.attempts(CHALLENGE_ID, null, 0, 100, professor);

        verify(attempts).listByChallenge(eq(CHALLENGE_ID), eq(null), eq(PageRequest.of(0, 1)), any(CurrentUser.class));
        verify(attempts).listByChallenge(eq(CHALLENGE_ID), eq(null), eq(PageRequest.of(0, 100)), any(CurrentUser.class));
    }

    @Test
    void attemptsForwardTheCallerIdentityAndOrganization() {
        Authentication professor = authentication(USER_ID, "ROLE_PROFESSOR");

        controller.attempts(CHALLENGE_ID, AttemptStatus.STARTED, 3, 10, professor);

        verify(attempts).listByChallenge(CHALLENGE_ID, AttemptStatus.STARTED, PageRequest.of(3, 10),
                new CurrentUser(USER_ID, false, TestOrganizations.TEST_ORGANIZATION));
    }

    @Test
    void attemptsRejectAPageOutOfRangeBeforeReadingAnything() {
        Authentication professor = authentication(USER_ID, "ROLE_PROFESSOR");

        assertThatThrownBy(() -> controller.attempts(CHALLENGE_ID, null, -1, 20, professor))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> controller.attempts(CHALLENGE_ID, null, 0, 0, professor))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> controller.attempts(CHALLENGE_ID, null, 0, -5, professor))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> controller.attempts(CHALLENGE_ID, null, 0, 101, professor))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> controller.attempts(CHALLENGE_ID, AttemptStatus.COMPLETED, -3, 500, professor))
                .isInstanceOf(ValidationException.class);
        verifyNoInteractions(attempts);
    }

    private static Authentication authentication(UUID userId, String role) {
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                userId.toString(), "token", List.of(new SimpleGrantedAuthority(role)));
        authentication.setDetails(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION));
        return authentication;
    }
}
