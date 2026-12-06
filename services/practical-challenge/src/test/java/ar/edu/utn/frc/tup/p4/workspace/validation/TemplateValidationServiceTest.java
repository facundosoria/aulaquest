package ar.edu.utn.frc.tup.p4.workspace.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateContentFacts;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateRepositoryAccess;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitTreeTruncatedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationProperties;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidationService;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidator;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.ValidationMode;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationStatus;
import ar.edu.utn.frc.tup.p4.workspace.validation.infrastructure.TemplateValidationStore;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.LimitsRule;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.PathSafetyRule;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The service and the certification gate: what each deployment mode does with a verdict, that an infrastructure
 * failure is never invalid content, and that the same commits are validated only once.
 */
class TemplateValidationServiceTest {

    private static final String CHALLENGE = "challenge-1";

    private static final String MAIN = "a".repeat(40);

    private static final String TESTS = "b".repeat(40);

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-29T12:00:00Z"), ZoneOffset.UTC);

    private final WorkspaceService workspace = mock(WorkspaceService.class);

    private final TemplateValidationStore store = mock(TemplateValidationStore.class);

    private final PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);

    private final GitProviderPort provider = mock(GitProviderPort.class);

    private final TemplateValidationProperties properties = new TemplateValidationProperties();

    private final PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id(CHALLENGE)
            .repositoryUrl("local://template").build();

    private TemplateValidationService service;

    @BeforeEach
    void wiresTheService() {
        TemplateValidator validator = new TemplateValidator(List.of(new PathSafetyRule(), new LimitsRule()), CLOCK);
        service = new TemplateValidationService(workspace, validator, store, challenges, properties, CLOCK);
        when(challenges.findByIdWithCatalog(CHALLENGE)).thenReturn(Optional.of(challenge));
        when(workspace.contentFacts(challenge)).thenReturn(new TemplateContentFacts(ProgrammingLanguage.JAVA, null,
                FrontendKind.NONE, JavaProjectLayout.INSTANCE, "", true));
        when(workspace.templateRepositoryAccess(any())).thenReturn(new TemplateRepositoryAccess(provider,
                new GitCourseConfig(GitProviderType.LOCAL, "org", "local://")));
        when(workspace.missingContentAt(any(), any(), any())).thenReturn(List.of());
        when(store.find(any(), any(), any(), any())).thenReturn(Optional.empty());
        when(store.peek(any(), any(), any(), any())).thenReturn(Optional.empty());
        challenge.recordVersionCommitSha(MAIN);
        challenge.recordTestsVersionCommitSha(TESTS);
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.of(challenge));
        when(store.save(any(), any(), any())).thenAnswer(call -> call.getArgument(2));
        when(provider.readBlobs(any(), any(), any(), any(), anyInt())).thenReturn(Map.of());
        tree(MAIN, "src/Main.java");
        tree(TESTS, "grading.yml");
    }

    @Test
    void offNeverValidatesAndNeverBlocksTheCertification() {
        properties.setMode(ValidationMode.OFF);

        assertThat(service.allowsCertification(CHALLENGE, MAIN, TESTS)).isTrue();
        assertThat(service.defersCertification()).isFalse();
        assertThat(service.summary(CHALLENGE)).isEmpty();

        verifyNoInteractions(workspace, store, provider);
    }

    @Test
    void shadowStoresTheVerdictButNeverChangesTheCertification() {
        properties.setMode(ValidationMode.SHADOW);
        tree(MAIN, "src/aux.java");

        assertThat(service.allowsCertification(CHALLENGE, MAIN, TESTS)).isTrue();

        verify(store).save(eq(CHALLENGE), any(), org.mockito.ArgumentMatchers.argThat(
                report -> report.status() == ValidationStatus.INVALID));
        assertThat(service.defersCertification()).isFalse();
    }

    @Test
    void onBlocksTheCertificationOfAnythingButAValidTemplate() {
        properties.setMode(ValidationMode.ON);

        assertThat(service.allowsCertification(CHALLENGE, MAIN, TESTS)).isTrue();
        tree(MAIN, "src/aux.java");
        assertThat(service.allowsCertification(CHALLENGE, MAIN, TESTS)).isFalse();
        assertThat(service.defersCertification()).isTrue();
    }

    @Test
    void onAllowsAValidTemplateWithWarnings() {
        properties.setMode(ValidationMode.ON);
        when(store.find(CHALLENGE, MAIN, TESTS, TemplateValidator.VERSION)).thenReturn(Optional.of(stored(
                ValidationStatus.VALID_WITH_WARNINGS)));

        assertThat(service.allowsCertification(CHALLENGE, MAIN, TESTS)).isTrue();
    }

    @Test
    void theSameCommitsAreNotReadAgainOnceTheyHaveAStoredVerdict() {
        properties.setMode(ValidationMode.ON);
        when(store.find(CHALLENGE, MAIN, TESTS, TemplateValidator.VERSION)).thenReturn(Optional.of(stored(
                ValidationStatus.VALID)));

        TemplateValidationReport report = service.validate(challenge, MAIN, TESTS);

        assertThat(report.status()).isEqualTo(ValidationStatus.VALID);
        verify(provider, never()).listTree(any(), any(), any());
        verify(store, never()).save(any(), any(), any());
    }

    @Test
    void aProviderFailureIsAnInfrastructureErrorNotInvalidContent() {
        properties.setMode(ValidationMode.ON);
        when(provider.listTree(any(), any(), eq(MAIN))).thenThrow(new ProviderTransientException("down"));

        TemplateValidationReport report = service.validate(challenge, MAIN, TESTS);

        assertThat(report.status()).isEqualTo(ValidationStatus.ERROR);
        assertThat(report.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.category()).isEqualTo(DiagnosticCategory.INFRASTRUCTURE);
            assertThat(diagnostic.repairable()).isFalse();
        });
        assertThat(service.allowsCertification(CHALLENGE, MAIN, TESTS)).isFalse();
    }

    @Test
    void aTruncatedTreeIsReportedAsTooLargeToListAndNeverAsAPartialVerdict() {
        when(provider.listTree(any(), any(), eq(MAIN))).thenThrow(new GitTreeTruncatedException("cut"));

        TemplateValidationReport report = service.validate(challenge, MAIN, TESTS);

        assertThat(report.status()).isEqualTo(ValidationStatus.ERROR);
        assertThat(report.diagnostics().get(0).message()).contains("too large");
    }

    @Test
    void shadowAllowsAndOnBlocksWhenTheValidationCannotRunAtAll() {
        when(challenges.findByIdWithCatalog(CHALLENGE)).thenReturn(Optional.empty());

        properties.setMode(ValidationMode.SHADOW);
        assertThat(service.allowsCertification(CHALLENGE, MAIN, TESTS)).isTrue();
        properties.setMode(ValidationMode.ON);
        assertThat(service.allowsCertification(CHALLENGE, MAIN, TESTS)).isFalse();

        when(challenges.findByIdWithCatalog(CHALLENGE)).thenThrow(new IllegalStateException("database down"));
        properties.setMode(ValidationMode.SHADOW);
        assertThat(service.allowsCertification(CHALLENGE, MAIN, TESTS)).isTrue();
        properties.setMode(ValidationMode.ON);
        assertThat(service.allowsCertification(CHALLENGE, MAIN, TESTS)).isFalse();
    }

    @Test
    void theContentStatusSummaryBlocksOnlyWhenTheValidationIsEnforced() {
        when(store.peek(CHALLENGE, MAIN, TESTS, TemplateValidator.VERSION))
                .thenReturn(Optional.of(stored(ValidationStatus.INVALID)));

        properties.setMode(ValidationMode.SHADOW);
        assertThat(service.summary(CHALLENGE)).get().satisfies(summary -> {
            assertThat(summary.status()).isEqualTo("INVALID");
            assertThat(summary.blocking()).isFalse();
        });
        properties.setMode(ValidationMode.ON);
        assertThat(service.summary(CHALLENGE)).get().satisfies(summary -> assertThat(summary.blocking()).isTrue());
    }

    @Test
    void theSummaryNeverSpeaksForAnOlderVersionThatFinishedLater() {
        properties.setMode(ValidationMode.ON);
        // Solo hay un reporte (el de una versión anterior): para el par actual no se informa nada.
        when(store.latest(CHALLENGE)).thenReturn(Optional.of(stored(ValidationStatus.INVALID)));

        assertThat(service.summary(CHALLENGE)).isEmpty();
        verify(store, never()).latest(CHALLENGE);
        assertThat(service.currentOrLatest(challenge)).get()
                .satisfies(report -> assertThat(report.status()).isEqualTo(ValidationStatus.INVALID));
    }

    @Test
    void theCurrentReportWinsOverALaterFinishingOlderOne() {
        when(store.peek(CHALLENGE, MAIN, TESTS, TemplateValidator.VERSION))
                .thenReturn(Optional.of(stored(ValidationStatus.VALID)));
        when(store.latest(CHALLENGE)).thenReturn(Optional.of(stored(ValidationStatus.INVALID)));

        assertThat(service.currentOrLatest(challenge)).get()
                .satisfies(report -> assertThat(report.status()).isEqualTo(ValidationStatus.VALID));
    }

    @Test
    void aTemplateOverTheInventoryLimitsDownloadsNoContentAndSaysSo() {
        properties.setMode(ValidationMode.SHADOW);
        properties.setMaxFiles(1);
        when(provider.listTree(any(), any(), eq(MAIN))).thenReturn(List.of(
                new GitTreeEntry("a.java", "100644", "blob", 3L, "a"),
                new GitTreeEntry("b.java", "100644", "blob", 3L, "b")));

        TemplateValidationReport report = service.validate(challenge, MAIN, TESTS);

        assertThat(report.diagnostics()).anyMatch(diagnostic -> "INV-004".equals(diagnostic.code()));
        verify(workspace, never()).missingContentAt(any(), any(), any());
        verify(provider, never()).readBlobs(any(), any(), eq(MAIN), any(), anyInt());
    }

    @Test
    void aSuccessfulRevalidationRetriesTheCertificationOfTheCurrentVersion() {
        properties.setMode(ValidationMode.ON);

        TemplateValidationReport report = service.revalidate(challenge);

        assertThat(report.status().allowsCertification()).isTrue();
        verify(workspace).certifyFinalizedMainVersion(CHALLENGE, MAIN);
    }

    @Test
    void aRevalidationThatFailsOrFindsErrorsCertifiesNothing() {
        properties.setMode(ValidationMode.ON);
        tree(MAIN, "src/aux.java");
        service.revalidate(challenge);
        when(provider.listTree(any(), any(), eq(MAIN))).thenThrow(new ProviderTransientException("down"));
        service.revalidate(challenge);

        verify(workspace, never()).certifyFinalizedMainVersion(any(), any());
    }

    @Test
    void anAbsentTestsBranchIsValidatedAsAbsentNotAsAnEmptyCommit() {
        properties.setMode(ValidationMode.SHADOW);

        TemplateValidationReport report = service.validate(challenge, MAIN, null);

        assertThat(report.testsSha()).isNull();
        verify(provider, never()).listTree(any(), any(), eq(TESTS));
        verify(workspace).missingContentAt(challenge, MAIN, null);
    }

    private void tree(String sha, String path) {
        when(provider.listTree(any(), any(), eq(sha))).thenReturn(List.of(
                new GitTreeEntry(path, "100644", "blob", 3L, "deadbeef")));
    }

    private static TemplateValidationReport stored(ValidationStatus status) {
        return new TemplateValidationReport(status, TemplateValidator.VERSION, MAIN, TESTS, 1, 3, 0,
                status == ValidationStatus.INVALID ? 1 : 0, 0, List.of(), List.of(), CLOCK.instant());
    }
}
