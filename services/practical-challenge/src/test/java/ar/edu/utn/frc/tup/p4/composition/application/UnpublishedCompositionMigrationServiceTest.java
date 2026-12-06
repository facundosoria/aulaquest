package ar.edu.utn.frc.tup.p4.composition.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineEntity;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineRepository;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineEntity;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteLease;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceGitStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * What the unpublished composition migration writes, what it refuses, and the guarantees a one-off Git rewrite owes
 * to a challenge nobody published yet.
 */
class UnpublishedCompositionMigrationServiceTest {

    private static final String CHALLENGE = "challenge-1";
    private static final String OTHER = "challenge-2";
    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final UUID OTHER_ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000002");
    private static final String MAIN_SHA = "a".repeat(40);
    private static final String TESTS_SHA = "b".repeat(40);
    private static final String MOVED_SHA = "c".repeat(40);
    private static final String REPOSITORY = "org/challenge-1";

    private static final String GRADING = "suites:\n  - id: back\n    select: { classes: [ej4.ABasic] }\n";
    private static final String MAPPED_GRADING = GRADING + "suite_to_component:\n  back: api-a\n";

    private static final String EVALUATION = "{\"composition_version\":2,\"selected_components\":[\"api-a\"],"
            + "\"components\":[{\"component_id\":\"api-a\",\"hidden_tests\":[{\"id\":\"basic\",\"task\":\"tests\","
            + "\"path\":\"tests/components/api-a/src/test/java/ej4/ABasic.java\"}]}]}";

    private static final String MAPPED_EVALUATION = "{\n"
            + "  \"composition_version\" : 2,\n"
            + "  \"selected_components\" : [ \"api-a\" ],\n"
            + "  \"components\" : [ {\n"
            + "    \"component_id\" : \"api-a\",\n"
            + "    \"source_root\" : \"api\",\n"
            + "    \"hidden_tests\" : [ {\n"
            + "      \"id\" : \"basic\",\n"
            + "      \"task\" : \"tests\",\n"
            + "      \"path\" : \"tests/components/api-a/src/test/java/ej4/ABasic.java\"\n"
            + "    } ]\n"
            + "  } ]\n"
            + "}\n";

    private static final String WITHOUT_HIDDEN_TESTS = "{\"composition_version\":2,"
            + "\"selected_components\":[\"api-a\",\"web-ui\"],\"components\":[{\"component_id\":\"api-a\","
            + "\"hidden_tests\":[]}]}";

    private static final String COMPOSITION = "{\"composition_version\":2,\"catalog_version\":1,\"components\":["
            + "{\"id\":\"api-a\",\"root\":\"api\"},{\"id\":\"web-ui\",\"root\":\"web\"}]}";

    private static final String STACK_COMPOSITION = "{\"composition_version\":2,\"catalog_version\":1,"
            + "\"components\":[{\"id\":\"api\",\"root\":\"components/api\"}]}";

    private static final String STACK_EVALUATION = "{\"composition_version\":2,\"selected_components\":[\"api\"],"
            + "\"components\":[{\"component_id\":\"api\",\"source_root\":\"components/api\","
            + "\"hidden_tests\":[]}]}";

    private static final String JAVA_STACK_GRADING =
            "suites:\n  - id: students\n    select: { classes: [ar.edu.utn.hidden.StudentPrefixHiddenTest] }\n";

    private static final String JAVA_CLASSIC_TEST =
            "tests/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java";
    private static final String JAVA_COMPONENT_TEST =
            "tests/components/api/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java";
    private static final String JAVA_HIDDEN_TEST = "package ar.edu.utn.hidden; class StudentPrefixHiddenTest {}";
    private static final String STACK_REFERENCE = "tests/reference/ar/edu/utn/student/StudentService.java";
    private static final String STACK_STARTER =
            "tests/components/api/src/test/java/ar/edu/utn/hidden/ApiStarterTest.java";

    private static final String GRADING_PATH = "tests/grading.yml";
    private static final String EVALUATION_PATH = "tests/composition-evaluation.json";
    private static final String COMPOSITION_PATH = ".tpi/composition.json";

    private PracticalChallengeJpaRepository challenges;
    private PublicationStore publications;
    private BugFixBaselineRepository bugFixBaselines;
    private RefactoringBaselineRepository refactoringBaselines;
    private TemplateWriteCoordinator coordinator;
    private CompositionMigrationProperties properties;
    private RecordingProvider provider;
    private BranchMapReader refReader;
    private boolean pinned;
    private OrganizationGitRepositoryConfigPort organizationConfigs;
    private UnpublishedCompositionMigrationService service;

    @BeforeEach
    void buildsTheService() {
        challenges = mock(PracticalChallengeJpaRepository.class);
        publications = mock(PublicationStore.class);
        bugFixBaselines = mock(BugFixBaselineRepository.class);
        refactoringBaselines = mock(RefactoringBaselineRepository.class);
        coordinator = mock(TemplateWriteCoordinator.class);
        when(coordinator.acquire(any(), any(), any()))
                .thenReturn(new TemplateWriteLease(UUID.randomUUID(), CHALLENGE, "op", "token", Instant.EPOCH));
        properties = new CompositionMigrationProperties();
        provider = new RecordingProvider();
        refReader = new BranchMapReader(provider);
        pinned = false;
        organizationConfigs = organizationId -> {
            if (OTHER_ORGANIZATION.equals(organizationId)) {
                throw new OrganizationGitRepositoryNotConfiguredException("The organization has no integration");
            }
            return new OrganizationGitRepositoryConfig(GitProviderType.GITHUB, "org",
                    URI.create("https://api.github.test"), 1L);
        };
        service = new UnpublishedCompositionMigrationService(challenges, publications, bugFixBaselines,
                refactoringBaselines, (challengeId, testsSha) -> pinned, organizationConfigs,
                new GitProviderFactory(List.of(provider)), refReader, coordinator, properties);
    }

    @Test
    void migratesAnUnpublishedCompositionAndCommitsTheDerivedBytes() {
        givenChallenge(CHALLENGE, ORGANIZATION);
        givenTestsBranch(GRADING, EVALUATION);

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.MIGRATED);
            assertThat(outcome.testsSha()).isEqualTo("0".repeat(39) + "1");
        });
        assertThat(provider.commits).singleElement().satisfies(committed -> {
            assertThat(committed.branch()).isEqualTo("tests");
            assertThat(committed.files()).extracting(WorkspaceFile::path)
                    .containsExactly(GRADING_PATH, EVALUATION_PATH);
            assertThat(committed.files()).extracting(WorkspaceFile::content)
                    .containsExactly(MAPPED_GRADING, MAPPED_EVALUATION);
            assertThat(committed.deletedPaths()).isEmpty();
        });
        verify(coordinator).recordCandidate(any(), any(), any());
        verify(coordinator).complete(any(), any());
    }

    @Test
    void aLegacyGradingFileAtTheRootKeepsItsPathAndStillGetsTheMap() {
        givenChallenge(CHALLENGE, ORGANIZATION);
        provider.trees.put(MAIN_SHA, List.of(new WorkspaceFile(COMPOSITION_PATH, COMPOSITION)));
        provider.trees.put(TESTS_SHA, List.of(
                new WorkspaceFile("grading.yml", GRADING),
                new WorkspaceFile(EVALUATION_PATH, EVALUATION),
                new WorkspaceFile("tests/components/api-a/src/test/java/ej4/ABasic.java",
                        "package ej4; class ABasic {}")));

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).singleElement().satisfies(outcome ->
                assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.MIGRATED));
        assertThat(provider.commits).singleElement().satisfies(committed ->
                assertThat(committed.files()).extracting(WorkspaceFile::path)
                        .containsExactly("grading.yml", EVALUATION_PATH));
        assertThat(provider.commits).singleElement().satisfies(committed ->
                assertThat(committed.files().get(0).content()).contains("suite_to_component:"));
    }

    @Test
    void aTemplateWithAPrefixKeepsItsOwnPathsAndASecondRunWritesNothing() {
        givenChallenge(CHALLENGE, ORGANIZATION);
        provider.trees.put(MAIN_SHA, List.of(new WorkspaceFile(COMPOSITION_PATH, COMPOSITION)));
        provider.trees.put(TESTS_SHA, List.of(
                new WorkspaceFile("template/" + GRADING_PATH, GRADING),
                new WorkspaceFile("template/" + EVALUATION_PATH, EVALUATION),
                new WorkspaceFile("template/tests/components/api-a/src/test/java/ej4/ABasic.java",
                        "package ej4; class ABasic {}")));

        CompositionMigrationReport first = service.migrate(all());

        assertThat(first.outcomes()).singleElement().satisfies(outcome ->
                assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.MIGRATED));
        assertThat(provider.commits).singleElement().satisfies(committed ->
                assertThat(committed.files()).extracting(WorkspaceFile::path)
                        .containsExactly("template/" + GRADING_PATH, "template/" + EVALUATION_PATH));

        CompositionMigrationReport second = service.migrate(all());

        assertThat(second.outcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.SKIPPED);
            assertThat(outcome.reason()).isEqualTo(CompositionMigrationReason.ALREADY_MIGRATED);
        });
        assertThat(provider.commits).hasSize(1);
    }

    @Test
    void addsTheSourceRootOfASelectedComponentThatHasNoHiddenTests() {
        givenChallenge(CHALLENGE, ORGANIZATION);
        givenTestsBranch(GRADING, WITHOUT_HIDDEN_TESTS);

        service.migrate(all());

        assertThat(provider.commits).singleElement().satisfies(committed -> {
            EvaluationDocument evaluation = CompositionParser.parseEvaluation(committed.files().get(1).content()
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)).document();
            assertThat(evaluation.components()).extracting(EvaluationDocument.ComponentEvaluation::componentId,
                    EvaluationDocument.ComponentEvaluation::sourceRoot)
                    .containsExactly(org.assertj.core.groups.Tuple.tuple("api-a", "api"),
                            org.assertj.core.groups.Tuple.tuple("web-ui", "web"));
        });
    }

    @Test
    void skipsAPublishedChallengeAndLeavesItsBranchUntouched() {
        givenChallenge(CHALLENGE, ORGANIZATION);
        givenTestsBranch(GRADING, EVALUATION);
        when(publications.findLatest(CHALLENGE)).thenReturn(Optional.of(
                mock(PublicationStore.StoredPublication.class)));

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.SKIPPED);
            assertThat(outcome.reason()).isEqualTo(CompositionMigrationReason.PUBLISHED);
        });
        assertThat(provider.commits).isEmpty();
        assertThat(provider.prepared).isEmpty();
        verifyNoInteractions(coordinator);
    }

    @Test
    void skipsAChallengeWithoutACompositionAndCreatesNoCommit() {
        givenChallenge(CHALLENGE, ORGANIZATION);
        provider.trees.put(MAIN_SHA, List.of(new WorkspaceFile("README.md", "no composition")));
        provider.trees.put(TESTS_SHA, testsBranch(GRADING, EVALUATION));

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.SKIPPED);
            assertThat(outcome.reason()).isEqualTo(CompositionMigrationReason.NO_COMPOSITION);
        });
        assertThat(provider.commits).isEmpty();
        assertThat(provider.prepared).isEmpty();
        verifyNoInteractions(coordinator);
    }

    @Test
    void skipsAChallengeWithoutAnEvaluationAndCreatesNoCommit() {
        givenChallenge(CHALLENGE, ORGANIZATION);
        provider.trees.put(MAIN_SHA, List.of(new WorkspaceFile(COMPOSITION_PATH, COMPOSITION)));
        provider.trees.put(TESTS_SHA, List.of(new WorkspaceFile(GRADING_PATH, GRADING)));

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.SKIPPED);
            assertThat(outcome.reason()).isEqualTo(CompositionMigrationReason.NO_EVALUATION);
        });
        assertThat(provider.commits).isEmpty();
        verifyNoInteractions(coordinator);
    }

    @Test
    void skipsAChallengeWithoutSelectedComponentsAndCreatesNoCommit() {
        givenChallenge(CHALLENGE, ORGANIZATION);
        givenTestsBranch(GRADING, "{\"composition_version\":2,\"components\":[]}");

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.SKIPPED);
            assertThat(outcome.reason()).isEqualTo(CompositionMigrationReason.NO_SELECTED_COMPONENTS);
        });
        assertThat(provider.commits).isEmpty();
        verifyNoInteractions(coordinator);
    }

    @Test
    void reportsAMixedSuiteAsFailedAndWritesNothing() {
        givenChallenge(CHALLENGE, ORGANIZATION);
        String duplicated = "{\"composition_version\":2,\"selected_components\":[\"api-a\",\"web-ui\"],"
                + "\"components\":[{\"component_id\":\"api-a\",\"hidden_tests\":[]}]}";
        provider.trees.put(MAIN_SHA, List.of(new WorkspaceFile(COMPOSITION_PATH, COMPOSITION)));
        provider.trees.put(TESTS_SHA, List.of(new WorkspaceFile(GRADING_PATH, GRADING),
                new WorkspaceFile(EVALUATION_PATH, duplicated),
                new WorkspaceFile("tests/components/api-a/ej4/ABasic.java", "class ABasic {}"),
                new WorkspaceFile("tests/components/web-ui/ej4/ABasic.java", "class ABasic {}")));

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.FAILED);
            assertThat(outcome.reason())
                    .isEqualTo(PracticalErrorCode.PRACTICAL_GRADING_SUITE_SPANS_COMPONENTS.name());
            assertThat(outcome.detail()).contains("back", "tests/components/api-a/", "tests/components/web-ui/");
        });
        assertThat(provider.commits).isEmpty();
        assertThat(provider.prepared).isEmpty();
        verifyNoInteractions(coordinator);
    }

    @Test
    void aDryRunReportsTheChangeAndWritesNothing() {
        givenChallenge(CHALLENGE, ORGANIZATION);
        givenTestsBranch(GRADING, EVALUATION);

        CompositionMigrationReport report = service.migrate(new CompositionMigrationCommand(true, List.of()));

        assertThat(report.dryRun()).isTrue();
        assertThat(report.outcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.WOULD_MIGRATE);
            assertThat(outcome.testsSha()).isEqualTo(TESTS_SHA);
        });
        assertThat(provider.commits).isEmpty();
        assertThat(provider.prepared).isEmpty();
        verifyNoInteractions(coordinator);
    }

    @Test
    void aSecondRunChangesNothingAndCreatesNoCommit() {
        givenChallenge(CHALLENGE, ORGANIZATION);
        givenTestsBranch(GRADING, EVALUATION);
        service.migrate(all());
        assertThat(provider.commits).hasSize(1);

        CompositionMigrationReport second = service.migrate(all());

        assertThat(second.outcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.SKIPPED);
            assertThat(outcome.reason()).isEqualTo(CompositionMigrationReason.ALREADY_MIGRATED);
        });
        assertThat(provider.commits).hasSize(1);
        assertThat(provider.prepared).hasSize(1);
        verify(coordinator, org.mockito.Mockito.times(1)).acquire(any(), any(), any());
    }

    @Test
    void skipsWhenTheTestsRefMovedSinceItWasRead() {
        givenChallenge(CHALLENGE, ORGANIZATION);
        givenTestsBranch(GRADING, EVALUATION);
        provider.movesTestsBeforeTheUpdate = true;

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.SKIPPED);
            assertThat(outcome.reason()).isEqualTo(CompositionMigrationReason.TESTS_REF_MOVED);
        });
        assertThat(provider.commits).isEmpty();
        verify(coordinator).fail(any(), org.mockito.ArgumentMatchers.eq("TESTS_REF_MOVED"));
    }

    @Test
    void skipsAChallengeWhoseAttemptsArePinnedToTheCurrentTests() {
        givenChallenge(CHALLENGE, ORGANIZATION);
        givenTestsBranch(GRADING, EVALUATION);
        pinned = true;

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.SKIPPED);
            assertThat(outcome.reason()).isEqualTo(CompositionMigrationReason.ATTEMPTS_PIN_TESTS);
        });
        assertThat(provider.commits).isEmpty();
        verifyNoInteractions(coordinator);
    }

    @Test
    void skipsABugFixingChallengeWhoseReadyBaselineUsesTheCurrentTests() {
        givenChallenge(CHALLENGE, ORGANIZATION, "java-bug-fixing-v1");
        givenTestsBranch(GRADING, EVALUATION);
        when(bugFixBaselines.findFirstByChallengeIdAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                CHALLENGE, TESTS_SHA, BaselineStatus.READY))
                .thenReturn(Optional.of(mock(BugFixBaselineEntity.class)));

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.SKIPPED);
            assertThat(outcome.reason()).isEqualTo(CompositionMigrationReason.BASELINE_PINNED);
        });
        assertThat(provider.commits).isEmpty();
        verifyNoInteractions(coordinator);
    }

    @Test
    void skipsARefactoringChallengeWhoseReadyBaselineUsesTheCurrentTests() {
        givenChallenge(CHALLENGE, ORGANIZATION, "java-refactoring-v1");
        givenTestsBranch(GRADING, EVALUATION);
        when(refactoringBaselines
                .findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                        CHALLENGE, MAIN_SHA, TESTS_SHA, ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus.READY))
                .thenReturn(Optional.of(mock(RefactoringBaselineEntity.class)));

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.SKIPPED);
            assertThat(outcome.reason()).isEqualTo(CompositionMigrationReason.BASELINE_PINNED);
        });
        assertThat(provider.commits).isEmpty();
        verifyNoInteractions(coordinator);
    }

    @Test
    void keepsMigratingTheRestOfTheBatchWhenOneChallengeFails() {
        PracticalChallengeEntity broken = PracticalChallengeEntity.builder().id(CHALLENGE)
                .organizationId(OTHER_ORGANIZATION).repositoryUrl(REPOSITORY).build();
        PracticalChallengeEntity healthy = PracticalChallengeEntity.builder().id(OTHER)
                .organizationId(ORGANIZATION).repositoryUrl("org/challenge-2").build();
        when(publications.findLatest(any())).thenReturn(Optional.empty());
        when(challenges.findAll(any(org.springframework.data.domain.Sort.class)))
                .thenReturn(List.of(broken, healthy));
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.of(broken));
        when(challenges.findById(OTHER)).thenReturn(Optional.of(healthy));
        provider.heads.put("main", MAIN_SHA);
        provider.heads.put("tests", TESTS_SHA);
        provider.trees.put(MAIN_SHA, List.of(new WorkspaceFile(COMPOSITION_PATH, COMPOSITION)));
        provider.trees.put(TESTS_SHA, testsBranch(GRADING, EVALUATION));

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).extracting(CompositionMigrationOutcome::challengeId,
                        CompositionMigrationOutcome::status, CompositionMigrationOutcome::reason)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(CHALLENGE,
                                CompositionMigrationOutcome.Status.FAILED,
                                CompositionMigrationReason.ORGANIZATION_UNAVAILABLE),
                        org.assertj.core.groups.Tuple.tuple(OTHER,
                                CompositionMigrationOutcome.Status.MIGRATED,
                                CompositionMigrationReason.MIGRATED));
        assertThat(provider.commits).hasSize(1);
    }

    @Test
    void migratesTheNamedChallengesOnly() {
        PracticalChallengeEntity named = PracticalChallengeEntity.builder().id(CHALLENGE)
                .organizationId(ORGANIZATION).repositoryUrl(REPOSITORY).build();
        when(publications.findLatest(any())).thenReturn(Optional.empty());
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.of(named));
        provider.heads.put("main", MAIN_SHA);
        provider.heads.put("tests", TESTS_SHA);
        provider.trees.put(MAIN_SHA, List.of(new WorkspaceFile(COMPOSITION_PATH, COMPOSITION)));
        provider.trees.put(TESTS_SHA, testsBranch(GRADING, EVALUATION));

        CompositionMigrationReport report = service.migrate(new CompositionMigrationCommand(false,
                List.of(CHALLENGE)));

        assertThat(report.outcomes()).singleElement().satisfies(outcome ->
                assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.MIGRATED));
    }

    @Test
    void movesTheClassicHiddenTestsOfAJavaStackDraftUnderItsBackendComponentAndASecondRunWritesNothing() {
        givenStackChallenge(ProgrammingLanguage.JAVA);
        provider.trees.put(TESTS_SHA, List.of(
                new WorkspaceFile(GRADING_PATH, JAVA_STACK_GRADING),
                new WorkspaceFile(EVALUATION_PATH, STACK_EVALUATION),
                new WorkspaceFile(STACK_REFERENCE, "// reference"),
                new WorkspaceFile(STACK_STARTER, "package ar.edu.utn.hidden; class ApiStarterTest {}"),
                new WorkspaceFile(JAVA_CLASSIC_TEST, JAVA_HIDDEN_TEST)));

        CompositionMigrationReport first = service.migrate(all());

        assertThat(first.outcomes()).singleElement().satisfies(outcome ->
                assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.MIGRATED));
        assertThat(provider.commits).singleElement().satisfies(committed -> {
            assertThat(committed.files()).contains(new WorkspaceFile(JAVA_COMPONENT_TEST, JAVA_HIDDEN_TEST));
            assertThat(committed.files()).filteredOn(file -> GRADING_PATH.equals(file.path()))
                    .singleElement().satisfies(grading ->
                            assertThat(grading.content()).contains("suite_to_component:", "students: api"));
            assertThat(committed.deletedPaths()).containsExactly(JAVA_CLASSIC_TEST);
        });
        assertThat(provider.trees.get(provider.heads.get("tests"))).extracting(WorkspaceFile::path)
                .contains(JAVA_COMPONENT_TEST, STACK_REFERENCE, GRADING_PATH, EVALUATION_PATH)
                .doesNotContain(JAVA_CLASSIC_TEST);

        CompositionMigrationReport second = service.migrate(all());

        assertThat(second.outcomes()).singleElement().satisfies(outcome ->
                assertThat(outcome.reason()).isEqualTo(CompositionMigrationReason.ALREADY_MIGRATED));
        assertThat(provider.commits).hasSize(1);
    }

    @Test
    void movesTheHiddenMsTestProjectOfACSharpStackDraftUnderItsBackendComponent() {
        givenStackChallenge(ProgrammingLanguage.CSHARP);
        provider.trees.put(TESTS_SHA, List.of(
                new WorkspaceFile(GRADING_PATH,
                        "suites:\n  - id: students\n    select: { classes: [Exercise.Hidden.StudentQueryTests] }\n"),
                new WorkspaceFile(EVALUATION_PATH, STACK_EVALUATION),
                new WorkspaceFile("tests/hidden/HiddenTests.csproj", "<Project/>"),
                new WorkspaceFile("tests/hidden/packages.lock.json", "{}"),
                new WorkspaceFile("tests/hidden/StudentQueryTests.cs",
                        "namespace Exercise.Hidden; public class StudentQueryTests {}")));

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).singleElement().satisfies(outcome ->
                assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.MIGRATED));
        assertThat(provider.commits).singleElement().satisfies(committed -> {
            assertThat(committed.files()).extracting(WorkspaceFile::path).contains(
                    "tests/components/api/hidden/HiddenTests.csproj",
                    "tests/components/api/hidden/packages.lock.json",
                    "tests/components/api/hidden/StudentQueryTests.cs");
            assertThat(committed.deletedPaths()).containsExactlyInAnyOrder("tests/hidden/HiddenTests.csproj",
                    "tests/hidden/packages.lock.json", "tests/hidden/StudentQueryTests.cs");
        });
    }

    @Test
    void keepsTheComponentCopyOfAStackDraftWhoseClassicHiddenTestDiffers() {
        givenStackChallenge(ProgrammingLanguage.JAVA);
        provider.trees.put(TESTS_SHA, List.of(
                new WorkspaceFile(GRADING_PATH, JAVA_STACK_GRADING),
                new WorkspaceFile(EVALUATION_PATH, STACK_EVALUATION),
                new WorkspaceFile(JAVA_COMPONENT_TEST, "// another hidden test"),
                new WorkspaceFile(JAVA_CLASSIC_TEST, JAVA_HIDDEN_TEST)));

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).singleElement().satisfies(outcome ->
                assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.MIGRATED));
        assertThat(provider.commits).singleElement().satisfies(committed -> {
            assertThat(committed.files()).extracting(WorkspaceFile::path).doesNotContain(JAVA_COMPONENT_TEST);
            assertThat(committed.deletedPaths()).containsExactly(JAVA_CLASSIC_TEST);
        });
    }

    @Test
    void refusesAStackDraftWhoseClassicHiddenTestFacesABlankComponentFile() {
        givenStackChallenge(ProgrammingLanguage.JAVA);
        provider.trees.put(TESTS_SHA, List.of(
                new WorkspaceFile(GRADING_PATH, JAVA_STACK_GRADING),
                new WorkspaceFile(EVALUATION_PATH, STACK_EVALUATION),
                new WorkspaceFile(JAVA_COMPONENT_TEST, ""),
                new WorkspaceFile(JAVA_CLASSIC_TEST, JAVA_HIDDEN_TEST)));

        CompositionMigrationReport report = service.migrate(all());

        assertThat(report.outcomes()).singleElement().satisfies(outcome -> {
            assertThat(outcome.status()).isEqualTo(CompositionMigrationOutcome.Status.FAILED);
            assertThat(outcome.reason()).isEqualTo(CompositionMigrationReason.HIDDEN_TEST_PATH_CONFLICT);
            assertThat(outcome.detail()).contains(JAVA_COMPONENT_TEST);
        });
        assertThat(provider.commits).isEmpty();
    }

    @Test
    void aChallengeWithoutAStackKeepsItsClassicHiddenTests() {
        givenChallenge(CHALLENGE, ORGANIZATION);
        provider.trees.put(MAIN_SHA, List.of(new WorkspaceFile(COMPOSITION_PATH, COMPOSITION)));
        List<WorkspaceFile> branch = new ArrayList<>(testsBranch(GRADING, EVALUATION));
        branch.add(new WorkspaceFile("tests/src/test/java/ej4/Classic.java", "package ej4; class Classic {}"));
        provider.trees.put(TESTS_SHA, branch);

        service.migrate(all());

        assertThat(provider.commits).singleElement().satisfies(committed -> {
            assertThat(committed.deletedPaths()).isEmpty();
            assertThat(committed.files()).extracting(WorkspaceFile::path)
                    .containsExactly(GRADING_PATH, EVALUATION_PATH);
        });
    }

    private void givenStackChallenge(ProgrammingLanguage language) {
        LanguageEntity languageEntity = LanguageEntity.builder().id(language.name().toLowerCase(java.util.Locale.ROOT))
                .name(language.name()).build();
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id(CHALLENGE)
                .organizationId(ORGANIZATION).repositoryUrl(REPOSITORY)
                .stackId(language == ProgrammingLanguage.CSHARP ? "aspnet-core" : "spring-boot")
                .challengeType(ChallengeTypeEntity.builder().id("stack-v1")
                        .profile(ProfileEntity.builder().id("stack-profile").language(languageEntity).build())
                        .build())
                .versionCommitSha(MAIN_SHA).testsVersionCommitSha(TESTS_SHA).build();
        when(publications.findLatest(any())).thenReturn(Optional.empty());
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.of(challenge));
        when(challenges.findByIdWithCatalog(CHALLENGE)).thenReturn(Optional.of(challenge));
        when(challenges.findAll(any(org.springframework.data.domain.Sort.class))).thenReturn(List.of(challenge));
        provider.heads.put("main", MAIN_SHA);
        provider.heads.put("tests", TESTS_SHA);
        provider.trees.put(MAIN_SHA, List.of(new WorkspaceFile(COMPOSITION_PATH, STACK_COMPOSITION)));
    }

    private CompositionMigrationCommand all() {
        return new CompositionMigrationCommand(false, List.of());
    }

    private void givenChallenge(String challengeId, UUID organizationId) {
        givenChallenge(challengeId, organizationId, "java-v1");
    }

    private void givenChallenge(String challengeId, UUID organizationId, String typeId) {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id(challengeId)
                .organizationId(organizationId).repositoryUrl(REPOSITORY)
                .challengeType(ChallengeTypeEntity.builder().id(typeId).build())
                .versionCommitSha(MAIN_SHA).testsVersionCommitSha(TESTS_SHA).build();
        when(publications.findLatest(any())).thenReturn(Optional.empty());
        when(challenges.findById(challengeId)).thenReturn(Optional.of(challenge));
        when(challenges.findAll(any(org.springframework.data.domain.Sort.class))).thenReturn(List.of(challenge));
        provider.heads.put("main", MAIN_SHA);
        provider.heads.put("tests", TESTS_SHA);
    }

    private void givenTestsBranch(String grading, String evaluation) {
        provider.trees.put(MAIN_SHA, List.of(new WorkspaceFile(COMPOSITION_PATH, COMPOSITION)));
        provider.trees.put(TESTS_SHA, testsBranch(grading, evaluation));
    }

    private static List<WorkspaceFile> testsBranch(String grading, String evaluation) {
        return List.of(new WorkspaceFile(GRADING_PATH, grading),
                new WorkspaceFile(EVALUATION_PATH, evaluation),
                new WorkspaceFile("tests/components/api-a/src/test/java/ej4/ABasic.java",
                        "package ej4; class ABasic {}"));
    }

    /** Git provider double that records every commit and branch move. */
    private static final class RecordingProvider implements GitProviderPort {

        private final Map<String, List<WorkspaceFile>> trees = new HashMap<>();
        private final Map<String, String> heads = new HashMap<>();
        private final List<CommitCommand> prepared = new ArrayList<>();
        private final List<CommitCommand> commits = new ArrayList<>();
        private boolean movesTestsBeforeTheUpdate;
        private int counter;

        @Override
        public GitProviderType getProviderType() {
            return GitProviderType.GITHUB;
        }

        @Override
        public boolean supportsPreparedRefUpdate() {
            return true;
        }

        @Override
        public PreparedCommit prepareCommit(GitCourseConfig courseConfig, String repositoryId, String baseRef,
                CommitCommand command) {
            prepared.add(command);
            String base = heads.getOrDefault(command.branch(), MAIN_SHA);
            String sha = shaOf(++counter);
            List<WorkspaceFile> merged = new ArrayList<>(trees.getOrDefault(base, List.of()));
            command.files().forEach(file -> {
                merged.removeIf(existing -> existing.path().equals(file.path()));
                merged.add(file);
            });
            if (command.deletedPaths() != null) {
                merged.removeIf(existing -> command.deletedPaths().contains(existing.path()));
            }
            trees.put(sha, List.copyOf(merged));
            return new PreparedCommit(sha, base);
        }

        @Override
        public CommitResult updateRefCas(GitCourseConfig courseConfig, String repositoryId, String branch,
                String expectedOldSha, String newSha) {
            if (movesTestsBeforeTheUpdate) {
                movesTestsBeforeTheUpdate = false;
                heads.put("tests", MOVED_SHA);
            }
            if (!java.util.Objects.equals(heads.get(branch), expectedOldSha)) {
                throw new RepositoryConflictException("The tests branch moved");
            }
            heads.put(branch, newSha);
            commits.add(prepared.get(prepared.size() - 1));
            return new CommitResult(newSha, branch, Instant.EPOCH);
        }

        @Override
        public List<WorkspaceFile> getRepositoryFiles(GitCourseConfig courseConfig, String repositoryId,
                String ref) {
            return trees.getOrDefault(ref, List.of());
        }

        private static String shaOf(int value) {
            return "0".repeat(39) + value;
        }

        @Override
        public WorkspaceRepository getOrCreateStudentRepository(GitCourseConfig courseConfig,
                CreateWorkspaceCommand command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public WorkspaceRepository createTemplateRepository(GitCourseConfig courseConfig,
                CreateTemplateCommand command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CommitResult commitCode(GitCourseConfig courseConfig, String repositoryId, CommitCommand command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<WorkspaceFile> getFiles(GitCourseConfig courseConfig, String repositoryId, String ref,
                boolean includeTestArtifacts) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void ensureBranch(GitCourseConfig courseConfig, String repositoryId, String branch,
                String sourceBranch) {
            throw new UnsupportedOperationException();
        }

        @Override
        public WorkspaceRepository getOrCreatePlatformRepository(GitCourseConfig courseConfig,
                String repositoryName) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CommitResult commitToPlatformRepository(GitCourseConfig courseConfig, String repositoryId,
                String branch, List<WorkspaceFile> files, String message) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary> getCommitHistory(
                GitCourseConfig courseConfig, String repositoryId, String ref, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public WorkspaceGitStatus checkStatus(GitCourseConfig courseConfig) {
            throw new UnsupportedOperationException();
        }
    }

    /** Branch map double driven by the provider heads. */
    private static final class BranchMapReader implements TemplateRefReader {

        private final RecordingProvider provider;

        private BranchMapReader(RecordingProvider provider) {
            this.provider = provider;
        }

        @Override
        public TemplateRefMap readBranchRefs(String challengeId) {
            Map<String, String> map = new HashMap<>();
            provider.heads.forEach((branch, sha) -> map.put("refs/heads/" + branch, sha));
            return new TemplateRefMap(map);
        }
    }
}
