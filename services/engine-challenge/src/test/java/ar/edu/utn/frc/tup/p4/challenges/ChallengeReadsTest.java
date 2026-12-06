package ar.edu.utn.frc.tup.p4.challenges;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAccess;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeReads;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCatalogResponse;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeListQuery;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeListResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeOpeningResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeVersionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.PracticalAuthoringContextResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeListFilter;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

/** Visibility rule of the catalog listed by other services. */
@ExtendWith(MockitoExtension.class)
class ChallengeReadsTest {
    private static final PageRequest PAGE = PageRequest.of(2, 5);

    private final CurrentUser viewer = new CurrentUser(UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION);

    @Mock
    private ChallengeRepository challenges;
    @Mock
    private AcademicVersions versions;
    @Mock
    private ChallengeAccess access;

    private ChallengeReads reads;

    @BeforeEach
    void setUp() {
        reads = new ChallengeReads(challenges, versions, access);
    }

    @ParameterizedTest
    @NullSource
    @EnumSource(value = ChallengeStatus.class, names = "PUBLISHED")
    void serviceCatalogQueriesOnlyPublishedChallengesFromAllAuthors(ChallengeStatus requested) {
        ChallengeListFilter published = new ChallengeListFilter(null, null, ChallengeStatus.PUBLISHED,
                ChallengeType.PRACTICAL, ChallengeDifficulty.MEDIUM, false, null, false, null, null);
        when(challenges.findForList(published, PAGE)).thenReturn(Page.empty(PAGE));

        ChallengeListResponse response = reads.serviceCatalog(requested, ChallengeType.PRACTICAL,
                ChallengeDifficulty.MEDIUM, PAGE);

        verify(challenges).findForList(published, PAGE);
        assertThat(response.page()).isEqualTo(2);
        assertThat(response.size()).isEqualTo(5);
    }

    @ParameterizedTest
    @EnumSource(value = ChallengeStatus.class, names = "PUBLISHED", mode = EnumSource.Mode.EXCLUDE)
    void serviceCatalogAnswersAnEmptyPageForAnyOtherStatusWithoutQuerying(ChallengeStatus requested) {
        ChallengeListResponse response = reads.serviceCatalog(requested, null, null, PAGE);

        assertThat(response.content()).isEmpty();
        assertThat(response.page()).isEqualTo(2);
        assertThat(response.size()).isEqualTo(5);
        assertThat(response.totalElements()).isZero();
        assertThat(response.totalPages()).isZero();
        verifyNoInteractions(challenges, versions);
    }

    @Test
    void professorListingKeepsTheRequestedStatusAndArchivedFlag() {
        ChallengeListFilter expected = new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, null, ChallengeStatus.DRAFT, null, null, true,
                null, false, null, null);
        when(challenges.findForList(expected, PAGE)).thenReturn(Page.empty(PAGE));

        reads.list(null, ChallengeStatus.DRAFT, null, null, new ChallengeListQuery(true, null, false, null, null), PAGE,
                viewer);

        verify(challenges).findForList(expected, PAGE);
    }

    @Test
    void professorListingForwardsTheRefinementsBeforePaging() {
        UUID author = UUID.randomUUID();
        ChallengeListFilter expected = new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, author, null, ChallengeType.THEORETICAL, null,
                false, "recursion", true, false, null);
        when(challenges.findForList(expected, PAGE)).thenReturn(Page.empty(PAGE));

        reads.list(author, null, ChallengeType.THEORETICAL, null,
                new ChallengeListQuery(false, "  recursion ", true, false, null), PAGE, viewer);

        verify(challenges).findForList(expected, PAGE);
    }

    @Test
    void serviceCatalogNeverAppliesRefinements() {
        ChallengeListFilter published = new ChallengeListFilter(null, null, ChallengeStatus.PUBLISHED, null, null,
                false, null, false, null, null);
        when(challenges.findForList(published, PAGE)).thenReturn(Page.empty(PAGE));

        reads.serviceCatalog(null, null, null, PAGE);

        verify(challenges).findForList(published, PAGE);
    }

    @Test
    void catalogReturnsIdentityAuthorStatusVersionAndTypeWithoutLoadingAcademicDetails() {
        UUID id = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id).authorId(author).status(ChallengeStatus.ARCHIVED)
                .currentVersion(3).type(ChallengeType.PRACTICAL).build();
        when(access.find(id)).thenReturn(challenge);

        ChallengeCatalogResponse response = reads.catalog(id);

        assertThat(response.id()).isEqualTo(id);
        assertThat(response.authorId()).isEqualTo(author);
        assertThat(response.status()).isEqualTo(ChallengeStatus.ARCHIVED);
        assertThat(response.currentVersion()).isEqualTo(3);
        assertThat(response.type()).isEqualTo(ChallengeType.PRACTICAL);
        verifyNoInteractions(versions);
    }

    @Test
    void historyAndOpeningRequireOwnershipAndReturnOwnedData() {
        UUID id = UUID.randomUUID();
        CurrentUser owner = new CurrentUser(UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION);
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id).opensAt(LocalDateTime.of(2026, 11, 1, 9, 0))
                .build();
        when(access.readable(id, owner)).thenReturn(challenge);
        when(versions.history(id)).thenReturn(List.of());

        assertThat(reads.history(id, owner)).isEmpty();
        ChallengeOpeningResponse opening = reads.opening(id, owner);
        assertThat(opening.opensAt()).isEqualTo(challenge.getOpensAt());
        verify(versions).history(id);
    }

    @Test
    void numberedVersionMapsHistoricalFieldsAndDefaults() {
        UUID id = UUID.randomUUID();
        CurrentUser owner = new CurrentUser(UUID.randomUUID(), false, TestOrganizations.TEST_ORGANIZATION);
        ChallengeVersionEntity version = ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(id)
                .versionNumber(2).title("History").description("Older wording").difficulty(ChallengeDifficulty.BASIC)
                .mandatory(true).retries(2).approvalThreshold(70).contentReference("material-v2")
                .createdBy(owner.id()).createdAt(LocalDateTime.of(2026, 10, 1, 12, 0)).build();
        when(versions.numbered(id, 2)).thenReturn(version);

        ChallengeVersionResponse response = reads.version(id, 2, owner);

        assertThat(response.title()).isEqualTo("History");
        assertThat(response.versionNumber()).isEqualTo(2);
        assertThat(response.changedFields()).isEmpty();
        assertThat(response.settings().xpSemantics()).isEqualTo("FLAT");
        verify(access).readable(id, owner);
    }

    @Test
    void practicalAuthoringRejectsTheoreticalAndArchivedChallenges() {
        UUID id = UUID.randomUUID();
        ChallengeEntity theoretical = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id).type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.DRAFT).build();
        when(access.find(id)).thenReturn(theoretical);
        assertThatThrownBy(() -> reads.practicalAuthoring(id, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(ChallengeNotFoundException.class);

        ChallengeEntity archived = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id).type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.ARCHIVED).build();
        when(access.find(id)).thenReturn(archived);
        assertThatThrownBy(() -> reads.practicalAuthoring(id, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(ChallengeNotFoundException.class);
        verifyNoInteractions(versions);
    }

    @Test
    void practicalAuthoringTellsTheIdeTutorialOnlyForTheTutorial() {
        UUID id = UUID.randomUUID();
        for (boolean tutorial : new boolean[] {true, false}) {
            ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                    .id(id).authorId(UUID.randomUUID()).type(ChallengeType.PRACTICAL)
                    .status(ChallengeStatus.PUBLISHED).currentVersion(1).ideTutorial(tutorial).build();
            ChallengeVersionEntity current = ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(id)
                    .versionNumber(1).title("T").difficulty(ChallengeDifficulty.BASIC).build();
            when(access.find(id)).thenReturn(challenge);
            when(versions.current(challenge)).thenReturn(current);

            assertThat(reads.practicalAuthoring(id, TestOrganizations.TEST_ORGANIZATION).ideTutorial())
                    .isEqualTo(tutorial ? Boolean.TRUE : null);
        }
    }

    @Test
    void practicalAuthoringAnswersNotFoundToAnotherOrganization() {
        UUID id = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id)
                .type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED).currentVersion(1).build();
        when(access.find(id)).thenReturn(challenge);

        assertThatThrownBy(() -> reads.practicalAuthoring(id, TestOrganizations.OTHER))
                .isInstanceOf(ChallengeNotFoundException.class);
        verifyNoInteractions(versions);
    }

    @Test
    void practicalAuthoringReturnsCurrentMetadataForActivePracticalChallenge() {
        UUID id = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id).authorId(author).type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.PUBLISHED).currentVersion(4).build();
        ChallengeVersionEntity current = ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(id)
                .versionNumber(4).title("Workspace task").difficulty(ChallengeDifficulty.ADVANCED).build();
        when(access.find(id)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(current);

        PracticalAuthoringContextResponse response = reads.practicalAuthoring(id, TestOrganizations.TEST_ORGANIZATION);

        assertThat(response.challengeId()).isEqualTo(id);
        assertThat(response.authorId()).isEqualTo(author);
        assertThat(response.status()).isEqualTo("PUBLISHED");
        assertThat(response.title()).isEqualTo("Workspace task");
        assertThat(response.difficulty()).isEqualTo("ADVANCED");
        assertThat(response.currentVersion()).isEqualTo(4);
    }

    @Test
    void theoreticalAuthoringReturnsCourseCohortOfActiveTheoreticalChallenge() {
        UUID id = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        String cohort = UUID.randomUUID().toString();
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id)
                .authorId(author).courseCohortId(cohort).type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.DRAFT).currentVersion(1).build();
        ChallengeVersionEntity current = ChallengeVersionEntity.builder().id(UUID.randomUUID()).challengeId(id)
                .versionNumber(1).title("Quiz").difficulty(ChallengeDifficulty.ADVANCED).build();
        when(access.find(id)).thenReturn(challenge);
        when(versions.current(challenge)).thenReturn(current);

        PracticalAuthoringContextResponse response = reads.theoreticalAuthoring(id, TestOrganizations.TEST_ORGANIZATION);

        assertThat(response.authorId()).isEqualTo(author);
        assertThat(response.type()).isEqualTo("THEORETICAL");
        assertThat(response.courseCohortId()).isEqualTo(cohort);
    }

    @Test
    void theoreticalAuthoringRejectsPracticalArchivedAndForeignChallenges() {
        UUID id = UUID.randomUUID();
        ChallengeEntity practical = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id)
                .type(ChallengeType.PRACTICAL).status(ChallengeStatus.DRAFT).build();
        when(access.find(id)).thenReturn(practical);
        assertThatThrownBy(() -> reads.theoreticalAuthoring(id, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(ChallengeNotFoundException.class);

        ChallengeEntity archived = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id)
                .type(ChallengeType.THEORETICAL).status(ChallengeStatus.ARCHIVED).build();
        when(access.find(id)).thenReturn(archived);
        assertThatThrownBy(() -> reads.theoreticalAuthoring(id, TestOrganizations.TEST_ORGANIZATION))
                .isInstanceOf(ChallengeNotFoundException.class);

        ChallengeEntity active = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id)
                .type(ChallengeType.THEORETICAL).status(ChallengeStatus.PUBLISHED).build();
        when(access.find(id)).thenReturn(active);
        assertThatThrownBy(() -> reads.theoreticalAuthoring(id, TestOrganizations.OTHER))
                .isInstanceOf(ChallengeNotFoundException.class);
        verifyNoInteractions(versions);
    }
}
