package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.ReviewMode;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Review mode of a delivery: SQL, inline, preview and tests-only (desktop reviewer gate). */
class ReviewModeResolverTest {

    private PracticalChallengeCatalog catalog;
    private ChallengeEnvironmentPort environment;
    private ReviewModeResolver resolver;
    private AttemptEntity attempt;

    @BeforeEach
    void setUp() {
        catalog = mock(PracticalChallengeCatalog.class);
        environment = mock(ChallengeEnvironmentPort.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<ChallengeEnvironmentPort> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(environment);
        resolver = new ReviewModeResolver(catalog, provider);
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id("type-1").build();
        attempt = AttemptEntity.builder()
                .id("attempt-1")
                .practicalChallenge(PracticalChallengeEntity.builder().challengeType(type).build())
                .build();
    }

    @Test
    void sqlAnswersAreReviewedAsSql() {
        when(catalog.typeOf(attempt.getPracticalChallenge().getChallengeType()))
                .thenReturn(ChallengeType.SQL_QUERY);

        assertThat(resolver.resolve(attempt)).isEqualTo(ReviewMode.SQL_REVIEW);
    }

    @Test
    void inlineAnswersAreReviewedAsStaticText() {
        when(catalog.typeOf(attempt.getPracticalChallenge().getChallengeType()))
                .thenReturn(ChallengeType.BUG_HUNTING);

        assertThat(resolver.resolve(attempt)).isEqualTo(ReviewMode.STATIC_ONLY);
    }

    @Test
    void workspaceWithAFrontendPortPreviewsTheFront() {
        when(catalog.typeOf(attempt.getPracticalChallenge().getChallengeType()))
                .thenReturn(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
        when(environment.stackOf(attempt)).thenReturn(Map.of(
                "toolchains", List.of(Map.of("alias", "node")),
                "ports", List.of(Map.of("name", "frontend"))));

        assertThat(resolver.resolve(attempt)).isEqualTo(ReviewMode.PREVIEW_FRONT);
    }

    @Test
    void workspaceWithoutAFrontendPortPreviewsTheBack() {
        when(catalog.typeOf(attempt.getPracticalChallenge().getChallengeType()))
                .thenReturn(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
        when(environment.stackOf(attempt)).thenReturn(Map.of(
                "toolchains", List.of(Map.of("alias", "maven")),
                "ports", List.of(Map.of("name", "http"))));

        assertThat(resolver.resolve(attempt)).isEqualTo(ReviewMode.PREVIEW_BACK);
    }

    @Test
    void workspaceWithoutToolchainsKeepsOnlyTheTests() {
        when(catalog.typeOf(attempt.getPracticalChallenge().getChallengeType()))
                .thenReturn(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
        when(environment.stackOf(attempt)).thenReturn(Map.of("toolchains", List.of()));

        assertThat(resolver.resolve(attempt)).isEqualTo(ReviewMode.TESTS_ONLY);
    }

    @Test
    void anUnavailableEnvironmentNeverOffersTheDesktop() {
        when(catalog.typeOf(attempt.getPracticalChallenge().getChallengeType()))
                .thenReturn(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
        when(environment.stackOf(attempt))
                .thenThrow(new AssessmentMisconfiguredException("app.stack", "missing"));

        assertThat(resolver.resolve(attempt)).isEqualTo(ReviewMode.TESTS_ONLY);
    }

    @Test
    void anUnknownCatalogTypeFallsBackToTheStack() {
        when(catalog.typeOf(attempt.getPracticalChallenge().getChallengeType()))
                .thenThrow(new IllegalStateException("unknown"));
        when(environment.stackOf(attempt)).thenReturn(Map.of(
                "toolchains", List.of(Map.of("alias", "maven"))));

        assertThat(resolver.resolve(attempt)).isEqualTo(ReviewMode.PREVIEW_BACK);
    }
}
