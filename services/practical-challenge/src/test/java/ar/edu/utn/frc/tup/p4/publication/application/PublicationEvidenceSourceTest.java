package ar.edu.utn.frc.tup.p4.publication.application;

import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionCapabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionValidationService;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationEvidenceSource.Observation;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence;
import ar.edu.utn.frc.tup.p4.publication.infrastructure.ConfiguredRuntimeDigests;
import ar.edu.utn.frc.tup.p4.publication.infrastructure.PublicationProperties;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingSuites;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** What a freeze is allowed to know: only canonical refs, composition files and verified sources. */
class PublicationEvidenceSourceTest {

    private static final String MAIN = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);
    private static final UUID VERSION = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final CompositionLimits LIMITS = new CompositionLimits(6);
    private static final String DIGEST = "sha256:" + "d".repeat(64);

    private static String fixture(String name) {
        try (InputStream stream = PublicationEvidenceSourceTest.class.getResourceAsStream("/composition/" + name)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private static PublicationEvidenceSource source(Baseline baseline, RuntimeDigests digests,
            ComponentTemplateSources templates, WorkspaceFile... files) {
        CompositionCapabilityService capabilities = new CompositionCapabilityService(
                definition -> Optional.empty(), LIMITS);
        CanonicalTemplate template = new CanonicalTemplate(baseline, List.of(files));
        CompositionValidationService validation = new CompositionValidationService(capabilities, LIMITS);
        validation.setScoringSuites(new GradingSuites());
        return new PublicationEvidenceSource((challengeId, professorId) -> template, validation, templates, digests);
    }

    private static ComponentTemplateSources noTemplates() {
        ComponentTemplateSources templates = mock(ComponentTemplateSources.class);
        when(templates.resolve(any(), any(), any())).thenReturn(TemplateSource.unavailable("NO_SOURCE", "none"));
        return templates;
    }

    private static WorkspaceFile composition() {
        return new WorkspaceFile(".tpi/composition.json",
                fixture("two-java-backends.json").replace("HTTP_SERVICE", "CONSOLE"));
    }

    private static WorkspaceFile evaluation() {
        return new WorkspaceFile("tests/composition-evaluation.json", fixture("two-java-backends.evaluation.json"));
    }

    @Test
    void aSelectedComponentWithoutTestsIsFrozenWithTheHashesOfItsFiles() {
        WorkspaceFile untested = new WorkspaceFile("tests/composition-evaluation.json",
                "{\"composition_version\": 2, \"selected_components\": [\"api-a\", \"api-b\"], \"components\": []}");

        PublicationEvidence evidence = source(new Baseline(VERSION, MAIN, TESTS), runtime -> Optional.of(DIGEST),
                noTemplates(), composition(), untested).observe("c1", "p1").evidence();

        assertThat(evidence.publishable()).isTrue();
        assertThat(ar.edu.utn.frc.tup.p4.publication.domain.PublicationFreezer.matchesRawHash(untested.content(),
                evidence.evaluationSha256())).isTrue();
        var outcome = ar.edu.utn.frc.tup.p4.publication.domain.PublicationFreezer.freeze(
                new ar.edu.utn.frc.tup.p4.publication.domain.PublicationRequest("c1", "op-1", "draft-rev-1", MAIN, TESTS,
                        VERSION, evidence.compositionSha256(), evidence.compositionCanonicalSha256(),
                        evidence.evaluationSha256()), evidence);
        assertThat(outcome.diagnostics()).isEmpty();
        assertThat(outcome.snapshot()).isNotNull();
    }

    @Test
    void theComponentsTheEvaluationDeclaresAreObservedForTheFreeze() {
        PublicationEvidence evidence = source(new Baseline(VERSION, MAIN, TESTS), runtime -> Optional.of(DIGEST),
                noTemplates(), composition(), evaluation()).observe("c1", "p1").evidence();

        assertThat(evidence.declaredComponents()).containsExactly("api-b", "api-a");
    }

    @Test
    void aSelectionWithoutEntriesIsDeclaredAndAnUnreadableEvaluationIsUnknown() {
        WorkspaceFile untested = new WorkspaceFile("tests/composition-evaluation.json",
                "{\"composition_version\": 2, \"selected_components\": [\"api-a\", \"api-b\"], \"components\": []}");

        PublicationEvidence selected = source(new Baseline(VERSION, MAIN, TESTS), runtime -> Optional.of(DIGEST),
                noTemplates(), composition(), untested).observe("c1", "p1").evidence();
        PublicationEvidence withoutEvaluation = source(new Baseline(VERSION, MAIN, TESTS),
                runtime -> Optional.of(DIGEST), noTemplates(), composition()).observe("c1", "p1").evidence();

        assertThat(selected.declaredComponents()).containsExactly("api-a", "api-b");
        assertThat(withoutEvaluation.declaredComponents()).isNull();
    }

    @Test
    void aChallengeWhoseSelectedComponentNoSuiteScoresIsStillFrozen() {
        WorkspaceFile grading = new WorkspaceFile("tests/grading.yml",
                "schemaVersion: 1\nprofile: java21-junit\nsuites: []\n");

        PublicationEvidence evidence = source(new Baseline(VERSION, MAIN, TESTS), runtime -> Optional.of(DIGEST),
                noTemplates(), composition(), evaluation(), grading).observe("c1", "p1").evidence();

        assertThat(evidence.publishable()).isTrue();
        assertThat(ar.edu.utn.frc.tup.p4.publication.domain.PublicationFreezer.freeze(
                new ar.edu.utn.frc.tup.p4.publication.domain.PublicationRequest("c1", "op-1", "draft-rev-1", MAIN, TESTS,
                        VERSION, evidence.compositionSha256(), evidence.compositionCanonicalSha256(),
                        evidence.evaluationSha256()), evidence).snapshot()).isNotNull();
    }

    @Test
    void aChallengeWhoseSuitesScoreItsComponentsIsFrozenToo() {
        WorkspaceFile grading = new WorkspaceFile("tests/grading.yml", "schemaVersion: 1\nprofile: java21-junit\n"
                + "suites:\n  - id: students\n    points: 100\nsuite_to_component:\n  students: api-b\n");

        PublicationEvidence evidence = source(new Baseline(VERSION, MAIN, TESTS), runtime -> Optional.of(DIGEST),
                noTemplates(), composition(), evaluation(), grading).observe("c1", "p1").evidence();

        assertThat(evidence.publishable()).isTrue();
    }

    @Test
    void aTemplateWithoutTheCompositionFileIsALegacyChallenge() {
        Observation observed = source(new Baseline(VERSION, MAIN, TESTS), runtime -> Optional.of(DIGEST),
                noTemplates(), new WorkspaceFile("README.md", "x")).observe("c1", "p1");

        assertThat(observed.compositionState()).isEqualTo(PublicationEvidenceSource.ABSENT);
        assertThat(observed.evidence()).isNull();
    }

    @Test
    void anUnreadableCompositionIsInvalidWithoutEvidence() {
        Observation observed = source(new Baseline(VERSION, MAIN, TESTS), runtime -> Optional.of(DIGEST),
                noTemplates(), new WorkspaceFile(".tpi/composition.json", "{\"composition_version\": 2, \"secret_marker\": 1}"))
                .observe("c1", "p1");

        assertThat(observed.compositionState()).isEqualTo(PublicationEvidenceSource.INVALID);
        assertThat(observed.evidence()).isNull();
    }

    @Test
    void observesRefsHashesGradingSourceAndVerifiedRuntimeDigests() {
        Observation observed = source(new Baseline(VERSION, MAIN, TESTS), runtime -> Optional.of(DIGEST),
                noTemplates(), composition(), evaluation()).observe("c1", "p1");

        PublicationEvidence evidence = observed.evidence();
        assertThat(observed.compositionState()).isEqualTo(PublicationEvidenceSource.PRESENT);
        assertThat(evidence.mainSha()).isEqualTo(MAIN);
        assertThat(evidence.testsSha()).isEqualTo(TESTS);
        assertThat(evidence.ledgerVersionId()).isEqualTo(VERSION);
        assertThat(evidence.compositionSha256()).matches("[0-9a-f]{64}");
        assertThat(evidence.compositionCanonicalSha256()).matches("[0-9a-f]{64}");
        assertThat(evidence.evaluationSha256()).matches("[0-9a-f]{64}");
        assertThat(evidence.publishable()).isTrue();
        assertThat(evidence.compositionJson()).isEqualTo(composition().content());
        assertThat(ar.edu.utn.frc.tup.p4.publication.domain.PublicationFreezer.matchesRawHash(evidence.compositionJson(),
                evidence.compositionSha256())).isTrue();
        assertThat(evidence.components()).extracting(item -> item.id()).containsExactly("api-a", "api-b");
        assertThat(evidence.components()).extracting(item -> item.runtimeDigest()).containsOnly(DIGEST);
        assertThat(evidence.components()).extracting(item -> item.template()).containsOnlyNulls();
    }

    @Test
    void anAbsentTestsBranchIsTheZeroShaAndAMissingLedgerStaysMissing() {
        PublicationEvidence evidence = source(new Baseline(null, MAIN, null), runtime -> Optional.of(DIGEST),
                noTemplates(), composition(), evaluation()).observe("c1", "p1").evidence();

        assertThat(evidence.testsSha()).isEqualTo("0".repeat(40));
        assertThat(evidence.ledgerVersionId()).isNull();
    }

    @Test
    void aRuntimeWithoutAVerifiedDigestIsNeverInvented() {
        PublicationEvidence evidence = source(new Baseline(VERSION, MAIN, TESTS), runtime -> Optional.empty(),
                noTemplates(), composition(), evaluation()).observe("c1", "p1").evidence();

        assertThat(evidence.components()).extracting(item -> item.runtimeDigest()).containsOnlyNulls();
    }

    @Test
    void theConfiguredAdapterResolvesJavaFromThePinnedStackImageAndNothingElse() {
        MockEnvironment pinnedStack = new MockEnvironment()
                .withProperty("app.assessment.stack.toolchain-alias", "maven")
                .withProperty("app.assessment.stack.image", "maven@" + DIGEST);

        PublicationEvidence pinned = source(new Baseline(VERSION, MAIN, TESTS),
                new ConfiguredRuntimeDigests(new PublicationProperties(), pinnedStack), noTemplates(),
                composition(), evaluation()).observe("c1", "p1").evidence();
        PublicationEvidence unpinned = source(new Baseline(VERSION, MAIN, TESTS),
                new ConfiguredRuntimeDigests(new PublicationProperties(), new MockEnvironment()), noTemplates(),
                composition(), evaluation()).observe("c1", "p1").evidence();

        assertThat(pinned.components()).extracting(item -> item.runtimeRef()).containsOnly("java");
        assertThat(pinned.components()).extracting(item -> item.runtimeDigest()).containsOnly(DIGEST);
        assertThat(unpinned.components()).extracting(item -> item.runtimeDigest()).containsOnlyNulls();
    }

    @Test
    void aVerifiedTemplateSourceBecomesAPinAndAnUnavailableOneDoesNot() {
        ComponentTemplateSources templates = mock(ComponentTemplateSources.class);
        when(templates.resolve(any(), any(), any())).thenReturn(
                TemplateSource.of("org/java-template", "c".repeat(40), ""));

        PublicationEvidence evidence = source(new Baseline(VERSION, MAIN, TESTS), runtime -> Optional.of(DIGEST),
                templates, composition(), evaluation()).observe("c1", "p1").evidence();

        assertThat(evidence.components()).allSatisfy(item -> {
            assertThat(item.template().repository()).isEqualTo("org/java-template");
            assertThat(item.template().commitSha()).isEqualTo("c".repeat(40));
        });
    }

    /** A frontend is pinned to the composite of the language of its backend, the one the editor scaffolded it from. */
    @Test
    void theFrontendOfACSharpChallengeIsPinnedToTheCSharpCompositeAndAJavaOneKeepsTheJavaComposite() {
        ComponentTemplateSources templates = mock(ComponentTemplateSources.class);
        when(templates.resolve(any(), any(), any())).thenAnswer(call -> TemplateSource.of("org/"
                + call.getArgument(0) + "-for-" + call.getArgument(2), "c".repeat(40), ""));
        String java = fixture("java-angular-v1-isomorphic.json");
        String csharp = java.replace("\"technology_id\": \"java\"", "\"technology_id\": \"csharp\"")
                .replace("\"runtime_ref\": \"java\"", "\"runtime_ref\": \"dotnet\"");

        PublicationEvidence csharpEvidence = source(new Baseline(VERSION, MAIN, TESTS), runtime -> Optional.empty(),
                templates, new WorkspaceFile(".tpi/composition.json", csharp)).observe("c1", "p1").evidence();
        PublicationEvidence javaEvidence = source(new Baseline(VERSION, MAIN, TESTS), runtime -> Optional.empty(),
                templates, new WorkspaceFile(".tpi/composition.json", java)).observe("c1", "p1").evidence();

        assertThat(csharpEvidence.components()).extracting(item -> item.template().repository())
                .containsExactly("org/csharp-for-CSHARP", "org/angular-for-CSHARP");
        assertThat(javaEvidence.components()).extracting(item -> item.template().repository())
                .containsExactly("org/java-for-JAVA", "org/angular-for-JAVA");
    }

    @Test
    void aCompositionWithoutAJavaOrCSharpBackendNamesNoLanguageSoTheNeutralDefaultApplies() {
        ComponentTemplateSources templates = mock(ComponentTemplateSources.class);
        when(templates.resolve(any(), any(), any())).thenAnswer(call -> TemplateSource.of("org/"
                + call.getArgument(0) + "-for-" + call.getArgument(2), "c".repeat(40), ""));
        String javascript = fixture("java-angular-v1-isomorphic.json")
                .replace("\"technology_id\": \"java\"", "\"technology_id\": \"javascript\"")
                .replace("\"runtime_ref\": \"java\"", "\"runtime_ref\": \"node\"");

        PublicationEvidence evidence = source(new Baseline(VERSION, MAIN, TESTS), runtime -> Optional.empty(),
                templates, new WorkspaceFile(".tpi/composition.json", javascript)).observe("c1", "p1").evidence();

        assertThat(evidence.components()).extracting(item -> item.template().repository())
                .containsExactly("org/javascript-for-null", "org/angular-for-null");
    }

    /** A mixed Java and C# composition names no single backend, so the challenge language decides, as in the scaffold. */
    @Test
    void aMixedJavaAndCSharpCompositionPinsTheFrontendToTheLanguageOfTheChallenge() {
        ComponentTemplateSources templates = mock(ComponentTemplateSources.class);
        when(templates.resolve(any(), any(), any())).thenAnswer(call -> TemplateSource.of("org/"
                + call.getArgument(0) + "-for-" + call.getArgument(2), "c".repeat(40), ""));
        String mixed = "{\"composition_version\": 2, \"catalog_version\": 1, \"components\": [\n"
                + component("api-java", "java", "BACKEND", "components/api-java") + ",\n"
                + component("api-cs", "csharp", "BACKEND", "components/api-cs") + ",\n"
                + component("web", "angular", "FRONTEND", "frontend") + "]}";
        CompositionCapabilityService capabilities = new CompositionCapabilityService(
                definition -> Optional.empty(), LIMITS);
        CanonicalTemplate template = new CanonicalTemplate(new Baseline(VERSION, MAIN, TESTS),
                List.of(new WorkspaceFile(".tpi/composition.json", mixed)));
        PublicationEvidenceSource csharpChallenge = new PublicationEvidenceSource(
                (challengeId, professorId) -> template, new CompositionValidationService(capabilities, LIMITS),
                templates, runtime -> Optional.empty(), challengeId -> ProgrammingLanguage.CSHARP);

        PublicationEvidence evidence = csharpChallenge.observe("c1", "p1").evidence();

        assertThat(evidence.components()).extracting(item -> item.template().repository())
                .containsExactly("org/java-for-CSHARP", "org/csharp-for-CSHARP", "org/angular-for-CSHARP");
    }

    private static String component(String id, String technology, String function, String root) {
        return "{\"id\": \"" + id + "\", \"technology_id\": \"" + technology + "\", \"runtime_ref\": \"x\", "
                + "\"function\": \"" + function + "\", \"mode\": \"CONSOLE\", \"root\": \"" + root + "\", "
                + "\"tasks\": [{\"id\": \"run\", \"kind\": \"RUN\"}], \"depends_on\": [], \"tests\": []}";
    }
}
