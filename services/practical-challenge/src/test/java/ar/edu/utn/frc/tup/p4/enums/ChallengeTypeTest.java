package ar.edu.utn.frc.tup.p4.enums;

import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class ChallengeTypeTest {

    @Test
    void onlySupportedChallengeTypesHaveAFlow() {
        assertThat(Arrays.stream(ChallengeType.values()).filter(ChallengeType::isSupported)).containsExactlyInAnyOrder(
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ChallengeType.SOKOBAN_CODE_GATES, ChallengeType.BUG_HUNTING,
                ChallengeType.BUG_FIXING, ChallengeType.REFACTORING, ChallengeType.CODE_COMPLETION,
                ChallengeType.SQL_QUERY, ChallengeType.ARCHITECTURE_AND_MICROSERVICES_MODELING,
                ChallengeType.VIRTUAL_PEER_CODE_REVIEW);
    }

    @Test
    void bugFixingIsSolvedInTheWorkspace() {
        assertThat(ChallengeType.BUG_FIXING.resolutionMode()).isEqualTo(ResolutionMode.WORKSPACE);
        assertThat(ChallengeType.BUG_FIXING.isInline()).isFalse();
    }

    @Test
    void architectureModelingIsSolvedInAWorkspace() {
        assertThat(ChallengeType.ARCHITECTURE_AND_MICROSERVICES_MODELING.resolutionMode())
                .isEqualTo(ResolutionMode.WORKSPACE);
    }

    @Test
    void bugHuntingAndCodeCompletionAreSolvedInTheBrowser() {
        assertThat(ChallengeType.BUG_HUNTING.isInline()).isTrue();
        assertThat(ChallengeType.CODE_COMPLETION.resolutionMode()).isEqualTo(ResolutionMode.INLINE);
        assertThat(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS.resolutionMode()).isEqualTo(ResolutionMode.WORKSPACE);
        assertThat(ChallengeType.REFACTORING.isInline()).isFalse();
    }

    @Test
    void virtualPeerReviewUsesInlineFlowWithoutWorkspace() {
        assertThat(ChallengeType.VIRTUAL_PEER_CODE_REVIEW.resolutionMode()).isEqualTo(ResolutionMode.INLINE);
        assertThat(ChallengeType.VIRTUAL_PEER_CODE_REVIEW.isSupported()).isTrue();
        assertThat(ChallengeType.VIRTUAL_PEER_CODE_REVIEW.isInline()).isTrue();
    }

    @Test
    void onlyBugHuntingAndCodeCompletionAreCodeInlineWhateverElseIsInline() {
        // Explicit on purpose: a type that becomes inline (for example a multi-file review) must opt in here,
        // never inherit the one-file, one-language restriction.
        assertThat(Arrays.stream(ChallengeType.values()).filter(type -> type.isCodeInline()))
                .containsExactlyInAnyOrder(ChallengeType.BUG_HUNTING, ChallengeType.CODE_COMPLETION);
        assertThat(ChallengeType.SQL_QUERY.isInline()).isTrue();
        assertThat(ChallengeType.SQL_QUERY.isCodeInline()).isFalse();
        assertThat(ChallengeType.VIRTUAL_PEER_CODE_REVIEW.isCodeInline()).isFalse();
        assertThat(ChallengeType.isCodeInline(null)).isFalse();
        assertThat(ChallengeType.isCodeInline(ChallengeType.BUG_HUNTING)).isTrue();
    }

    @Test
    void resolvesTheTypeFromTheIdOfItsCatalogRow() {
        assertThat(PracticalChallengeCatalog.typeOfId("java-bug-hunting-v1")).contains(ChallengeType.BUG_HUNTING);
        assertThat(PracticalChallengeCatalog.typeOfId("java-code-completion-v1")).contains(ChallengeType.CODE_COMPLETION);
        assertThat(PracticalChallengeCatalog.typeOfId("java-virtual-code-review-v1"))
                .contains(ChallengeType.VIRTUAL_PEER_CODE_REVIEW);
        assertThat(PracticalChallengeCatalog.typeOfId("type-1")).isEmpty();
        assertThat(PracticalChallengeCatalog.typeOfId(null)).isEmpty();
    }
}
