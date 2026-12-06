package ar.edu.utn.frc.tup.p4.assessment.similarity.application;

import ar.edu.utn.frc.tup.p4.assessment.similarity.SimilaritySettings;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.Fingerprint;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.FingerprintSet;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.SimilarityScorer;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.SourceFingerprinter;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.SourceText;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.SimilarityProperties;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.SimilarityRepository;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Registration of frozen attempts and the comparison a worker runs for each one. */
@SuppressWarnings("unchecked")
class SimilarityJobServiceTest {

    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");
    private static final String VARIANT = "variant-1";
    private static final SimilarityProperties SETTINGS = SimilaritySettings.withTries(true, 3);
    private static final String VERSION = SETTINGS.algorithmVersion();

    private final SimilarityRepository repository = mock(SimilarityRepository.class);
    private final SubmittedSourcePort port = mock(SubmittedSourcePort.class);
    private final ObjectProvider<SubmittedSourcePort> provider = mock(ObjectProvider.class);
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final FingerprintCodec codec = new FingerprintCodec(mapper);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private SimilarityJobService service;

    @BeforeEach
    void setUp() {
        when(provider.getIfAvailable()).thenReturn(port);
        when(repository.findCohortFragments(any(), anyString())).thenReturn(Map.of());
        when(repository.complete(any(), anyString(), anyString(), any())).thenReturn(true);
        service = new SimilarityJobService(repository, provider, codec, SETTINGS, clock, mapper);
    }

    private static AttemptEntity attempt(UUID organization, String sha, AttemptAnswerSource source, String drawnFrom) {
        return AttemptEntity.builder().id("attempt-1").organizationId(organization).submittedSha(sha)
                .answerSource(source).drawnFromChallengeId(drawnFrom)
                .practicalChallenge(PracticalChallengeEntity.builder().id(VARIANT).build()).build();
    }

    private static SimilarityRepository.Job job(String attemptId, int tries) {
        return new SimilarityRepository.Job(attemptId, ORGANIZATION, "challenge-1", VARIANT, tries, NOW);
    }

    private static String code(String prefix) {
        StringBuilder code = new StringBuilder();
        for (int index = 0; index < 14; index++) {
            code.append("int ").append(prefix).append(index).append("(int v) {\n  if (v > ").append(index)
                    .append(") {\n    return v * ").append(index + 2).append(";\n  }\n  while (v > 0) {\n")
                    .append("    v--;\n  }\n  return 0;\n}\n");
        }
        return code.toString();
    }

    private static String otherCode() {
        StringBuilder code = new StringBuilder("class Other {\n");
        for (int index = 0; index < 30; index++) {
            code.append("  void run").append(index).append("(String s) {\n    s = s.trim();\n")
                    .append("    System.out.println(s + \"x\");\n  }\n");
        }
        return code.append("}\n").toString();
    }

    private static FingerprintSet fingerprints(String path, String content) {
        return SourceFingerprinter.fingerprint(List.of(new SourceText(path, content)), Set.of(), SETTINGS.kgram(),
                SETTINGS.window());
    }

    private SimilarityRepository.SerializedFingerprints stored(String attemptId, String student, String path,
            String content) {
        FingerprintSet set = fingerprints(path, content);
        return new SimilarityRepository.SerializedFingerprints(attemptId, student, set.effectiveTokens(),
                codec.write(set));
    }

    private void claim(String attemptId) {
        when(repository.claimNext(any())).thenReturn(Optional.of(job(attemptId, 1))).thenReturn(Optional.empty());
        when(repository.findAttempt(attemptId, ORGANIZATION)).thenReturn(Optional.of(
                new SimilarityRepository.AttemptFacts(ORGANIZATION, "GIT", "a".repeat(40))));
    }

    private void source(String attemptId, String path, String content) {
        when(port.read(attemptId, ORGANIZATION)).thenReturn(Optional.of(new SubmittedSourcePort.Sources(
                List.of(new SourceText(path, content)), List.of())));
    }

    private List<SimilarityRepository.CohortPair> storedPairs() {
        ArgumentCaptor<List<SimilarityRepository.CohortPair>> pairs = ArgumentCaptor.forClass(List.class);
        verify(repository).replaceCohortPairs(any(), eq(VERSION), pairs.capture(), eq(NOW));
        return pairs.getValue();
    }

    @Test
    void registersAFrozenGitAttemptOnceWithItsOrganizationAndVariant() {
        service.register(attempt(ORGANIZATION, "a".repeat(40), AttemptAnswerSource.GIT, "challenge-1"));

        verify(repository).enqueue("attempt-1", ORGANIZATION, "challenge-1", VARIANT, NOW);
    }

    @Test
    void theChallengeIsTheVariantWhenNothingWasDrawn() {
        service.register(attempt(ORGANIZATION, "a".repeat(40), AttemptAnswerSource.GIT, null));

        verify(repository).enqueue("attempt-1", ORGANIZATION, VARIANT, VARIANT, NOW);
    }

    @Test
    void doesNotRegisterWithoutOrganizationCommitOrGitAnswerOrWhenDisabled() {
        service.register(attempt(null, "a".repeat(40), AttemptAnswerSource.GIT, null));
        service.register(attempt(ORGANIZATION, null, AttemptAnswerSource.GIT, null));
        service.register(attempt(ORGANIZATION, "a".repeat(40), AttemptAnswerSource.INLINE, null));
        new SimilarityJobService(repository, provider, codec, SimilaritySettings.withTries(false, 3), clock, mapper)
                .register(attempt(ORGANIZATION, "a".repeat(40), AttemptAnswerSource.GIT, null));

        verify(repository, never()).enqueue(anyString(), any(), anyString(), anyString(), any());
    }

    @Test
    void aFailureWhileRegisteringNeverBreaksTheDelivery() {
        doThrow(new IllegalStateException("db down")).when(repository)
                .enqueue(anyString(), any(), anyString(), anyString(), any());

        service.register(attempt(ORGANIZATION, "a".repeat(40), AttemptAnswerSource.GIT, null));

        verify(repository).enqueue(anyString(), any(), anyString(), anyString(), any());
    }

    @Test
    void runOnceRequeuesTheJobsOfAnOlderVersionReleasesStaleClaimsAndStopsWhenNothingIsDue() {
        when(repository.claimNext(any())).thenReturn(Optional.empty());
        when(repository.requeueOutdated(eq(VERSION), anyInt(), any())).thenReturn(7);
        when(repository.releaseStaleClaims(any())).thenReturn(1);

        assertThat(service.runOnce()).isZero();

        verify(repository).requeueOutdated(VERSION, 50, NOW);
        verify(repository).releaseStaleClaims(NOW.minus(Duration.ofMinutes(10)));
    }

    @Test
    void anAttemptThatIsNotInTheOrganizationIsSkippedForgottenAndItsCohortRebuilt() {
        when(repository.claimNext(any())).thenReturn(Optional.of(job("attempt-1", 1))).thenReturn(Optional.empty());
        when(repository.findAttempt("attempt-1", ORGANIZATION)).thenReturn(Optional.empty());

        assertThat(service.runOnce()).isEqualTo(1);

        verify(repository).forgetAttempt(job("attempt-1", 1), VERSION);
        verify(repository).replaceCohortPairs(eq(job("attempt-1", 1)), eq(VERSION), anyList(), eq(NOW));
        verify(repository).complete(job("attempt-1", 1), SimilarityRepository.SKIPPED, VERSION, NOW);
        verify(port, never()).read(anyString(), any());
    }

    @Test
    void aSubmissionWithTooFewTokensIsSkippedForgottenAndTheRestOfTheCohortRebuiltWithoutIt() {
        claim("attempt-1");
        source("attempt-1", "A.java", "int a = 1;");
        source("attempt-2", "B.java", code("b"));
        source("attempt-3", "C.java", code("c"));
        when(repository.findCohort(any(), eq(VERSION))).thenReturn(List.of(
                stored("attempt-2", "student-2", "B.java", code("b")),
                stored("attempt-3", "student-3", "C.java", code("c"))));

        service.runOnce();

        verify(repository).forgetAttempt(any(), eq(VERSION));
        verify(repository, never()).saveFingerprints(any(), anyString(), anyInt(), anyString(), any());
        assertThat(storedPairs()).extracting(SimilarityRepository.CohortPair::firstAttemptId)
                .containsExactly("attempt-2");
        verify(repository).complete(any(), eq(SimilarityRepository.SKIPPED), eq(VERSION), eq(NOW));
    }

    @Test
    void aSubmissionWithoutSourceIsSkippedAndForgotten() {
        claim("attempt-1");
        when(port.read("attempt-1", ORGANIZATION)).thenReturn(Optional.empty());

        service.runOnce();

        verify(repository).forgetAttempt(any(), eq(VERSION));
        verify(repository).complete(any(), eq(SimilarityRepository.SKIPPED), eq(VERSION), eq(NOW));
    }

    @Test
    void withoutAGitReaderEveryJobIsSkippedAndTheCohortIsRebuiltWithoutSnippets() {
        when(provider.getIfAvailable()).thenReturn(null);
        claim("attempt-1");
        when(repository.findCohort(any(), eq(VERSION))).thenReturn(List.of(
                stored("attempt-2", "student-2", "B.java", code("b")),
                stored("attempt-3", "student-3", "C.java", code("c"))));

        service.runOnce();

        assertThat(storedPairs()).singleElement().satisfies(pair -> assertThat(pair.fragmentsJson())
                .doesNotContain("snippet_a"));
        verify(repository).complete(any(), eq(SimilarityRepository.SKIPPED), eq(VERSION), eq(NOW));
    }

    @Test
    void storesThePairWithTheSmallerIdFirstAndTheSnippetsOfBothSides() {
        claim("attempt-2");
        source("attempt-2", "B.java", code("x"));
        source("attempt-1", "A.java", code("y"));
        when(repository.findCohort(any(), eq(VERSION))).thenReturn(List.of(
                stored("attempt-2", "student-2", "B.java", code("x")),
                stored("attempt-1", "student-1", "A.java", code("y"))));

        service.runOnce();

        verify(repository).saveFingerprints(any(), eq(VERSION), anyInt(), anyString(), eq(NOW));
        assertThat(storedPairs()).singleElement().satisfies(pair -> {
            assertThat(pair.firstAttemptId()).isEqualTo("attempt-1");
            assertThat(pair.secondAttemptId()).isEqualTo("attempt-2");
            assertThat(pair.score()).isGreaterThan(0.95);
            assertThat(pair.fragmentsJson()).contains("\"file_a\":\"A.java\"", "\"file_b\":\"B.java\"",
                    "snippet_a", "snippet_b");
        });
        verify(repository).complete(job("attempt-2", 1), SimilarityRepository.DONE, VERSION, NOW);
    }

    @Test
    void twoAttemptsOfTheSameStudentAreNeverPaired() {
        claim("attempt-2");
        source("attempt-2", "B.java", code("x"));
        when(repository.findCohort(any(), eq(VERSION))).thenReturn(List.of(
                stored("attempt-1", "student-1", "A.java", code("y")),
                stored("attempt-2", "student-1", "B.java", code("x"))));

        service.runOnce();

        assertThat(storedPairs()).isEmpty();
    }

    @Test
    void aPairOfOtherAttemptsKeepsItsSnippetsOnlyWhenItsStretchesDidNotChange() {
        claim("attempt-9");
        source("attempt-9", "Z.java", otherCode());
        source("attempt-1", "A.java", code("a"));
        source("attempt-3", "C.java", code("c"));
        SimilarityScorer.Rules rules = new SimilarityScorer.Rules(SETTINGS.minTokens(), SETTINGS.kgram(),
                SETTINGS.window(), SETTINGS.minMatchTokens(), SETTINGS.maxFragments());
        String unchanged = mapper.writeValueAsString(SimilarityScorer.compare(fingerprints("A.java", code("a")),
                fingerprints("B.java", code("b")), Set.of(), rules).orElseThrow().fragments());
        when(repository.findCohort(any(), eq(VERSION))).thenReturn(List.of(
                stored("attempt-1", "student-1", "A.java", code("a")),
                stored("attempt-2", "student-2", "B.java", code("b")),
                stored("attempt-3", "student-3", "C.java", code("c")),
                stored("attempt-9", "student-9", "Z.java", otherCode())));
        when(repository.findCohortFragments(any(), eq(VERSION))).thenReturn(Map.of(
                SimilarityRepository.pairKey("attempt-2", "attempt-1"), unchanged,
                SimilarityRepository.pairKey("attempt-1", "attempt-3"), "[{\"file_a\":\"old.java\",\"start_line_a\":1,"
                        + "\"end_line_a\":2,\"file_b\":\"old.java\",\"start_line_b\":1,\"end_line_b\":2}]"));

        service.runOnce();

        List<SimilarityRepository.CohortPair> pairs = storedPairs();
        assertThat(pairs).extracting(pair -> pair.firstAttemptId() + "~" + pair.secondAttemptId())
                .containsExactlyInAnyOrder("attempt-1~attempt-2", "attempt-1~attempt-3", "attempt-2~attempt-3");
        assertThat(fragmentsOf(pairs, "attempt-2")).isEqualTo(unchanged);
        assertThat(fragmentsOf(pairs, "attempt-3")).doesNotContain("old.java").contains("snippet_a", "snippet_b");
    }

    private static String fragmentsOf(List<SimilarityRepository.CohortPair> pairs, String second) {
        return pairs.stream().filter(pair -> "attempt-1".equals(pair.firstAttemptId())
                && second.equals(pair.secondAttemptId())).findFirst().orElseThrow().fragmentsJson();
    }

    @Test
    void aLowScoreIsNotStoredAndAnUnreadableOtherSideKeepsTheFragmentsWithoutItsSnippet() {
        claim("attempt-1");
        source("attempt-1", "A.java", code("x"));
        when(port.read("attempt-3", ORGANIZATION)).thenReturn(Optional.empty());
        when(repository.findCohort(any(), eq(VERSION))).thenReturn(List.of(
                stored("attempt-1", "student-1", "A.java", code("x")),
                new SimilarityRepository.SerializedFingerprints("attempt-2", "student-2", 200, codec.write(
                        new FingerprintSet(List.of("Z.java"), List.of(new Fingerprint(42L, 0, 1, 2, 0)), 200))),
                stored("attempt-3", null, "C.java", code("x"))));

        service.runOnce();

        assertThat(storedPairs()).singleElement().satisfies(pair -> {
            assertThat(pair.secondAttemptId()).isEqualTo("attempt-3");
            assertThat(pair.fragmentsJson()).contains("snippet_a").doesNotContain("snippet_b");
        });
    }

    @Test
    void aJobThatLostItsClaimStopsWithoutFailingOrClosingTheJob() {
        claim("attempt-1");
        source("attempt-1", "A.java", code("x"));
        doThrow(new SimilarityRepository.LostClaimException("attempt-1")).when(repository)
                .saveFingerprints(any(), anyString(), anyInt(), anyString(), any());

        assertThat(service.runOnce()).isEqualTo(1);

        verify(repository, never()).fail(any(), anyBoolean(), anyString(), any());
        verify(repository, never()).complete(any(), anyString(), anyString(), any());
        verify(repository, never()).replaceCohortPairs(any(), anyString(), anyList(), any());
    }

    @Test
    void aJobThatLostItsClaimRightBeforeClosingOnlyLogsIt() {
        claim("attempt-1");
        when(port.read("attempt-1", ORGANIZATION)).thenReturn(Optional.empty());
        when(repository.complete(any(), anyString(), anyString(), any())).thenReturn(false);

        assertThat(service.runOnce()).isEqualTo(1);

        verify(repository, never()).fail(any(), anyBoolean(), anyString(), any());
    }

    @Test
    void aFailureRetriesTheJobLaterAndGivesUpAfterTheLastTry() {
        when(repository.claimNext(any())).thenReturn(Optional.of(job("attempt-1", 1)),
                Optional.of(job("attempt-1", 3)), Optional.empty());
        when(repository.findAttempt(anyString(), any())).thenThrow(new IllegalStateException("git down"));

        service.runOnce();

        verify(repository).fail(job("attempt-1", 1), false, "COMPARISON_FAILED", NOW.plus(Duration.ofMinutes(1)));
        verify(repository).fail(job("attempt-1", 3), true, "COMPARISON_FAILED", NOW.plus(Duration.ofMinutes(1)));
        verify(repository, never()).complete(any(), anyString(), anyString(), any());
        verify(repository, never()).replaceCohortPairs(any(), anyString(), anyList(), any());
    }

    private static String smallCode(String prefix) {
        StringBuilder code = new StringBuilder();
        int functions = 0;
        while (fingerprints("S.java", code.toString()).effectiveTokens() < 60) {
            code.append("int ").append(prefix).append(functions).append("(int v) {\n  if (v > ").append(functions)
                    .append(") {\n    return v * ").append(functions + 2).append(";\n  }\n  while (v > 0) {\n")
                    .append("    v--;\n  }\n  return 0;\n}\n");
            functions++;
        }
        return code.toString();
    }

    @Test
    void aSixtyTokenSubmissionIsCompared() {
        String first = smallCode("x");
        String second = smallCode("y");
        assertThat(fingerprints("S.java", first).effectiveTokens()).isBetween(48, 99);
        claim("attempt-2");
        source("attempt-2", "B.java", first);
        source("attempt-1", "A.java", second);
        when(repository.findCohort(any(), eq(VERSION))).thenReturn(List.of(
                stored("attempt-2", "student-2", "B.java", first), stored("attempt-1", "student-1", "A.java", second)));

        service.runOnce();

        assertThat(storedPairs()).singleElement().satisfies(pair -> assertThat(pair.score()).isGreaterThan(0.9));
        verify(repository).complete(job("attempt-2", 1), SimilarityRepository.DONE, VERSION, NOW);
    }

    @Test
    void aSnippetIsCutAtTheLastFullLine() throws Exception {
        SimilarityProperties tight = new SimilarityProperties(true, 12, 8, 48, 30, 10, 4, 0.50, 0.20, 20, 100, 3,
                java.time.Duration.ofMinutes(10), 5, java.time.Duration.ofMinutes(1));
        service = new SimilarityJobService(repository, provider, codec, tight, clock, mapper);
        String first = code("x");
        String second = code("y");
        claim("attempt-2");
        source("attempt-2", "B.java", first);
        source("attempt-1", "A.java", second);
        when(repository.findCohort(any(), eq(VERSION))).thenReturn(List.of(
                stored("attempt-2", "student-2", "B.java", first), stored("attempt-1", "student-1", "A.java", second)));

        service.runOnce();

        var fragments = mapper.readTree(storedPairs().getFirst().fragmentsJson());
        Set<String> linesOfA = new java.util.HashSet<>(second.lines().toList());
        assertThat(fragments).isNotEmpty();
        for (var fragment : fragments) {
            String snippet = fragment.path("snippet_a").asString("");
            assertThat(snippet).isNotEmpty().hasSizeLessThanOrEqualTo(100);
            assertThat(snippet.lines()).allSatisfy(line -> assertThat(linesOfA).contains(line));
        }
    }
}
