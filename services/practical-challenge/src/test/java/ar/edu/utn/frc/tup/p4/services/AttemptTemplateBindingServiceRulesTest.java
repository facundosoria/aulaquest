package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ReferenceSolutionEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptContextChangedException;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationSnapshot;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Preflight, drift detection and binding of the template facts of an attempt. */
class AttemptTemplateBindingServiceRulesTest {

    private static final String REPOSITORY = "https://git.test/org/challenge-template";
    private static final String SHA = "a".repeat(40);
    private static final String OTHER_SHA = "b".repeat(40);
    private static final String TESTS_SHA = "t".repeat(40);
    private static final String STATEMENT = "statement";

    private BugFixBaselineService bugFixBaselines;
    private PracticalChallengeJpaRepository challenges;
    private ReferenceSolutionJpaRepository references;
    private AttemptJpaRepository attempts;
    private AttemptTemplateBindingJpaRepository bindings;
    private EvaluationRubricService rubrics;
    private AttemptTemplateBindingService service;

    @BeforeEach
    void setUp() {
        bugFixBaselines = mock(BugFixBaselineService.class);
        challenges = mock(PracticalChallengeJpaRepository.class);
        references = mock(ReferenceSolutionJpaRepository.class);
        attempts = mock(AttemptJpaRepository.class);
        bindings = mock(AttemptTemplateBindingJpaRepository.class);
        rubrics = mock(EvaluationRubricService.class);
        service = new AttemptTemplateBindingService(bugFixBaselines, challenges, references, attempts, bindings,
                rubrics);
        when(references.findFirstByChallengeIdOrderByRevisionNumberDesc(anyString())).thenReturn(Optional.empty());
        when(attempts.saveAndFlush(any(AttemptEntity.class))).thenAnswer(call -> call.getArgument(0));
    }

    // ---- prepare -------------------------------------------------------------------------------

    @Test
    void checksTheServedLanguageAndCapturesEveryFactOfTheChallenge() {
        PracticalChallengeEntity challenge = challenge();

        PreparedTemplateBinding prepared = service.prepare(challenge, new ResolvedBaseTemplate(REPOSITORY, SHA));

        verify(rubrics).requireServedLanguage(challenge);
        assertThat(prepared.getChallengeId()).isEqualTo("challenge-1");
        assertThat(prepared.getCourseId()).isEqualTo("course-1");
        assertThat(prepared.getChallengeRepository()).isEqualTo(REPOSITORY);
        assertThat(prepared.getChallengeCommitSha()).isEqualTo(SHA);
        assertThat(prepared.getTemplateRepository()).isEqualTo(REPOSITORY);
        assertThat(prepared.getStatementHash()).isEqualTo(sha256(STATEMENT));
        assertThat(prepared.getLatestRevisionId()).isNull();
        assertThat(prepared.getReferenceRevisionId()).isNull();
    }

    @Test
    void refusesATemplateWithoutAnImmutableVersion() {
        for (String commit : new String[] {null, "", "   "}) {
            assertThatThrownBy(() -> service.prepare(challenge(), new ResolvedBaseTemplate(REPOSITORY, commit)))
                    .isInstanceOf(ChallengeTemplateNotReadyException.class)
                    .hasMessageContaining("no immutable version");
        }
    }

    @Test
    void refusesATemplateResolvedFromAnotherCommitThanTheCertificate() {
        assertThatThrownBy(() -> service.prepare(challenge(), new ResolvedBaseTemplate(REPOSITORY, OTHER_SHA)))
                .isInstanceOf(ChallengeTemplateNotReadyException.class)
                .hasMessageContaining("not the certified sanitized commit");
    }

    @Test
    void hashesAMissingStatementLikeAnEmptyOne() {
        PracticalChallengeEntity noStatement = challengeWith(null);

        assertThat(service.prepare(noStatement, new ResolvedBaseTemplate(REPOSITORY, SHA)).getStatementHash())
                .isEqualTo(sha256(""));
    }

    @Test
    void reusesTheLatestReferenceOnlyWhenTemplateAndStatementStillMatchIt() {
        UUID latestId = UUID.randomUUID();
        ReferenceSolutionEntity matching = reference(latestId, SHA, sha256(STATEMENT));
        when(references.findFirstByChallengeIdOrderByRevisionNumberDesc("challenge-1"))
                .thenReturn(Optional.of(matching));

        PreparedTemplateBinding compatible = service.prepare(challenge(), new ResolvedBaseTemplate(REPOSITORY, SHA));
        assertThat(compatible.getLatestRevisionId()).isEqualTo(latestId);
        assertThat(compatible.getReferenceRevisionId()).isEqualTo(latestId);

        when(references.findFirstByChallengeIdOrderByRevisionNumberDesc("challenge-1"))
                .thenReturn(Optional.of(reference(latestId, OTHER_SHA, sha256(STATEMENT))));
        PreparedTemplateBinding oldTemplate = service.prepare(challenge(), new ResolvedBaseTemplate(REPOSITORY, SHA));
        assertThat(oldTemplate.getLatestRevisionId()).isEqualTo(latestId);
        assertThat(oldTemplate.getReferenceRevisionId()).isNull();

        when(references.findFirstByChallengeIdOrderByRevisionNumberDesc("challenge-1"))
                .thenReturn(Optional.of(reference(latestId, SHA, sha256("another statement"))));
        PreparedTemplateBinding oldStatement = service.prepare(challenge(),
                new ResolvedBaseTemplate(REPOSITORY, SHA));
        assertThat(oldStatement.getLatestRevisionId()).isEqualTo(latestId);
        assertThat(oldStatement.getReferenceRevisionId()).isNull();
    }

    @Test
    void buildsAnAttemptFromThePublishedRevisionWhenTheCurrentMainMovedAndFromTheCurrentOneOtherwise() {
        PublicationStore store = mock(PublicationStore.class);
        service.setPublications(store);
        StoredPublication moved = published(OTHER_SHA);
        StoredPublication unchanged = published(SHA);
        when(store.findLatest("challenge-1")).thenReturn(Optional.of(moved));

        assertThatThrownBy(() -> service.prepare(challenge(), new ResolvedBaseTemplate(REPOSITORY, SHA)))
                .isInstanceOf(ChallengeTemplateNotReadyException.class).hasMessageContaining("certified");
        assertThat(service.prepare(challenge(), new ResolvedBaseTemplate(REPOSITORY, OTHER_SHA))
                .getChallengeCommitSha()).isEqualTo(OTHER_SHA);

        when(store.findLatest("challenge-1")).thenReturn(Optional.of(unchanged));
        assertThat(service.prepare(challenge(), new ResolvedBaseTemplate(REPOSITORY, SHA))).isNotNull();

        when(store.findLatest("challenge-1")).thenReturn(Optional.empty());
        assertThat(service.prepare(challenge(), new ResolvedBaseTemplate(REPOSITORY, SHA))).isNotNull();
    }

    // ---- drift detection -----------------------------------------------------------------------

    @Test
    void namesEachFieldThatChangedSincePreparation() {
        assertDrift(prepared -> prepared, "other-challenge", "challenge");
        assertDrift(withCourse("another-course"), null, "course");
        assertDrift(withRepository("https://git.test/org/other"), null, "repository");
        assertDrift(withChallengeCommit(OTHER_SHA), null, "version");
        assertDrift(withSanitized(OTHER_SHA), null, "certificate");
        assertDrift(withTests("u".repeat(40)), null, "tests");
        assertDrift(withStatementHash(sha256("old statement")), null, "statement");
        assertDrift(withLatestRevision(UUID.randomUUID()), null, "reference");
    }

    @Test
    void doesNotReportTheChallengeWhenTheCallerDoesNotCompareIt() {
        PracticalChallengeEntity current = challenge();
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(current));
        when(attempts.findByIdForUpdate("attempt-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.completeProvisioning("attempt-1", prepared(), verified(), workspace(),
                "claim")).isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void listsAllTheChangedFieldsInOrderInTheMessage() {
        PracticalChallengeEntity current = challenge();
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(current));
        PreparedTemplateBinding prepared = withStatementHash("x").apply(withCourse("c2").apply(prepared()));

        assertThatThrownBy(() -> service.persist(attemptOf(current, "attempt-1"), prepared, verified()))
                .isInstanceOfSatisfying(AttemptContextChangedException.class, failure -> {
                    assertThat(failure.getFields()).containsExactly("course", "statement");
                    assertThat(failure.getMessage()).endsWith(": course, statement");
                });
    }

    @Test
    void refusesAChallengeThatIsNoLongerFoundWhileLocking() {
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.persist(attemptOf(challenge(), "attempt-1"), prepared(), verified()))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void refusesAPreparedBindingWhoseCertificateIsMissingOrDoesNotLineUp() {
        PracticalChallengeEntity noVersion = PracticalChallengeEntity.builder().id("challenge-1")
                .courseId("course-1").repositoryUrl(REPOSITORY).versionCommitSha(null)
                .sanitizedTemplateCommitSha(null).testsVersionCommitSha(TESTS_SHA).statement(STATEMENT)
                .challengeType(ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1").build())
                .creationDatetime(Instant.now()).version(1).build();
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(noVersion));
        PreparedTemplateBinding unversioned = withSanitized(null).apply(withChallengeCommit(null).apply(prepared()));
        assertThatThrownBy(() -> service.persist(attemptOf(noVersion, "a"), unversioned, verified()))
                .isInstanceOf(ChallengeTemplateNotReadyException.class).hasMessageContaining("not certified");

        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(challenge()));
        PreparedTemplateBinding otherTemplate = PreparedTemplateBinding.builder().challengeId("challenge-1")
                .courseId("course-1").challengeRepository(REPOSITORY).challengeCommitSha(SHA)
                .sanitizedTemplateCommitSha(SHA).templateRepository(REPOSITORY).templateCommitSha(OTHER_SHA)
                .testsCommitSha(TESTS_SHA).statementHash(sha256(STATEMENT)).build();
        assertThatThrownBy(() -> service.persist(attemptOf(challenge(), "a"), otherTemplate, verified()))
                .isInstanceOf(ChallengeTemplateNotReadyException.class).hasMessageContaining("not certified");
    }

    @Test
    void requiresTheBaselinesToBeReadyWhileLocking() {
        PracticalChallengeEntity current = challenge();
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(current));

        service.persist(attemptOf(current, "attempt-1"), prepared(), verified());

        verify(bugFixBaselines, org.mockito.Mockito.atLeastOnce()).requireReadyFor(eq(current), any(), any());
    }

    // ---- persist -------------------------------------------------------------------------------

    @Test
    void refusesASnapshotTheProviderDidNotVerify() {
        PracticalChallengeEntity current = challenge();
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(current));
        AttemptEntity attempt = attemptOf(current, "attempt-1");

        List<VerifiedTemplateSnapshot> unverified = java.util.Arrays.asList(null,
                new VerifiedTemplateSnapshot(OTHER_SHA, "w".repeat(40), "e".repeat(40)),
                new VerifiedTemplateSnapshot(SHA, null, "e".repeat(40)),
                new VerifiedTemplateSnapshot(SHA, " ", "e".repeat(40)),
                new VerifiedTemplateSnapshot(SHA, "w".repeat(40), null),
                new VerifiedTemplateSnapshot(SHA, "w".repeat(40), " "));
        for (VerifiedTemplateSnapshot snapshot : unverified) {
            assertThatThrownBy(() -> service.persist(attempt, prepared(), snapshot))
                    .isInstanceOf(ChallengeTemplateNotReadyException.class)
                    .hasMessageContaining("did not verify");
        }
        verify(attempts, never()).saveAndFlush(any(AttemptEntity.class));
    }

    @Test
    void refusesToPersistAnAttemptThatAlreadyExists() {
        PracticalChallengeEntity current = challenge();
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(current));
        when(attempts.existsById("attempt-1")).thenReturn(true);

        assertThatThrownBy(() -> service.persist(attemptOf(current, "attempt-1"), prepared(), verified()))
                .isInstanceOf(RepositoryConflictException.class).hasMessageContaining("already exists");
        verify(attempts, never()).saveAndFlush(any(AttemptEntity.class));
    }

    @Test
    void persistsTheAttemptPinsItsRubricAndBindsTheVerifiedSnapshot() {
        PracticalChallengeEntity current = challenge();
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(current));
        AttemptEntity attempt = attemptOf(current, "attempt-1");

        AttemptEntity saved = service.persist(attempt, prepared(), verified());

        assertThat(saved).isSameAs(attempt);
        verify(rubrics).pinNewAttempt(attempt, current);
        AttemptTemplateBindingEntity binding = savedBinding();
        assertThat(binding.getAttemptId()).isEqualTo("attempt-1");
        assertThat(binding.getTemplateRepository()).isEqualTo(REPOSITORY);
        assertThat(binding.getTemplateCommitSha()).isEqualTo(SHA);
        assertThat(binding.getSanitizedTemplateCommitSha()).isEqualTo(SHA);
        assertThat(binding.getWorkspaceCommitSha()).isEqualTo("w".repeat(40));
        assertThat(binding.getTreeSha()).isEqualTo("e".repeat(40));
        assertThat(binding.getStatementHash()).isEqualTo(sha256(STATEMENT));
        assertThat(binding.getVerifiedAt()).isNotNull();
    }

    // ---- completeProvisioning ------------------------------------------------------------------

    @Test
    void requiresAClaimTokenToCompleteProvisioning() {
        for (String token : new String[] {null, "", "  "}) {
            assertThatThrownBy(() -> service.completeProvisioning("attempt-1", prepared(), verified(), workspace(),
                    token)).isInstanceOf(RepositoryConflictException.class).hasMessageContaining("claim token");
        }
    }

    @Test
    void refusesToCompleteAnAttemptThatDoesNotExistBelongsElsewhereLeftProvisioningOrIsLeasedToAnotherRun() {
        PracticalChallengeEntity current = challenge();
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(current));

        when(attempts.findByIdForUpdate("attempt-1")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.completeProvisioning("attempt-1", prepared(), verified(), workspace(), "c"))
                .isInstanceOf(AttemptNotFoundException.class);

        PracticalChallengeEntity other = PracticalChallengeEntity.builder().id("other-challenge").build();
        when(attempts.findByIdForUpdate("attempt-1")).thenReturn(Optional.of(provisioning(other, "c")));
        assertThatThrownBy(() -> service.completeProvisioning("attempt-1", prepared(), verified(), workspace(), "c"))
                .isInstanceOf(RepositoryConflictException.class).hasMessageContaining("does not belong");

        AttemptEntity ready = AttemptEntity.builder().id("attempt-1").practicalChallenge(current)
                .provisioningStatus(ProvisioningStatus.READY).provisioningClaimToken("c").build();
        when(attempts.findByIdForUpdate("attempt-1")).thenReturn(Optional.of(ready));
        assertThatThrownBy(() -> service.completeProvisioning("attempt-1", prepared(), verified(), workspace(), "c"))
                .isInstanceOf(RepositoryConflictException.class).hasMessageContaining("left provisioning");

        when(attempts.findByIdForUpdate("attempt-1")).thenReturn(Optional.of(provisioning(current, "mine")));
        assertThatThrownBy(() -> service.completeProvisioning("attempt-1", prepared(), verified(), workspace(),
                "someone-else")).isInstanceOf(RepositoryConflictException.class)
                .hasMessageContaining("another run");
    }

    @Test
    void completesProvisioningBindingTheWorkspaceAndClearingTheLease() {
        PracticalChallengeEntity current = challenge();
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(current));
        AttemptEntity attempt = provisioning(current, "claim-1");
        when(attempts.findByIdForUpdate("attempt-1")).thenReturn(Optional.of(attempt));

        AttemptEntity saved = service.completeProvisioning("attempt-1", prepared(), verified(), workspace(),
                "claim-1");

        assertThat(saved).isSameAs(attempt);
        assertThat(saved.getProvisioningStatus()).isEqualTo(ProvisioningStatus.READY);
        assertThat(saved.getRepositoryUrl()).isEqualTo("https://git.test/ws/attempt-1");
        assertThat(saved.getProvisioningClaimToken()).isNull();
        verify(rubrics).pinNewAttempt(attempt, current);
        assertThat(savedBinding().getAttemptId()).isEqualTo("attempt-1");
    }

    @Test
    void verifiesTheSnapshotBeforeTouchingTheAttemptWhenCompleting() {
        PracticalChallengeEntity current = challenge();
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(current));

        assertThatThrownBy(() -> service.completeProvisioning("attempt-1", prepared(), null, workspace(), "c"))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        verify(attempts, never()).findByIdForUpdate(anyString());
    }

    // ---- stored binding lookups ----------------------------------------------------------------

    @Test
    void readsTheTemplateVersionAndRepositoryFromTheBindingOrFallsBackToTheChallenge() {
        AttemptEntity attempt = attemptOf(challenge(), "attempt-1");

        assertThat(service.templateVersion(attempt)).isEqualTo(SHA);
        assertThat(service.templateRepository(attempt)).isEqualTo(REPOSITORY);

        when(bindings.findById("attempt-1")).thenReturn(Optional.of(AttemptTemplateBindingEntity.builder()
                .attemptId("attempt-1").templateCommitSha(OTHER_SHA).templateRepository("https://git.test/bound")
                .build()));
        assertThat(service.templateVersion(attempt)).isEqualTo(OTHER_SHA);
        assertThat(service.templateRepository(attempt)).isEqualTo("https://git.test/bound");
    }

    @Test
    void readsTheOptionalBaselineFactsOfTheBindingOrNullWhenThereIsNone() {
        AttemptEntity attempt = attemptOf(challenge(), "attempt-1");
        assertThat(service.bugFixBaselineId(attempt)).isNull();
        assertThat(service.refactoringBaselineId(attempt)).isNull();
        assertThat(service.refactoringTestsCommitSha(attempt)).isNull();
        assertThat(service.refactoringSourceHash(attempt)).isNull();
        assertThat(service.typeRuleVersion(attempt)).isNull();

        UUID bugFix = UUID.randomUUID();
        UUID refactoring = UUID.randomUUID();
        when(bindings.findById("attempt-1")).thenReturn(Optional.of(AttemptTemplateBindingEntity.builder()
                .attemptId("attempt-1").bugFixBaselineId(bugFix).refactoringBaselineId(refactoring)
                .refactoringTestsCommitSha(TESTS_SHA).refactoringSourceHash("hash").typeRuleVersion(3).build()));

        assertThat(service.bugFixBaselineId(attempt)).isEqualTo(bugFix);
        assertThat(service.refactoringBaselineId(attempt)).isEqualTo(refactoring);
        assertThat(service.refactoringTestsCommitSha(attempt)).isEqualTo(TESTS_SHA);
        assertThat(service.refactoringSourceHash(attempt)).isEqualTo("hash");
        assertThat(service.typeRuleVersion(attempt)).isEqualTo(3);
    }

    // ---- helpers -------------------------------------------------------------------------------

    private void assertDrift(UnaryOperator<PreparedTemplateBinding> edit, String attemptChallengeId, String field) {
        PracticalChallengeEntity current = challenge();
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(current));
        AttemptEntity attempt = attemptOf(attemptChallengeId == null ? current
                : PracticalChallengeEntity.builder().id(attemptChallengeId).build(), "attempt-1");

        assertThatThrownBy(() -> service.persist(attempt, edit.apply(prepared()), verified()))
                .as(field).isInstanceOfSatisfying(AttemptContextChangedException.class,
                        failure -> assertThat(failure.getFields()).containsExactly(field));
    }

    private AttemptTemplateBindingEntity savedBinding() {
        ArgumentCaptor<AttemptTemplateBindingEntity> captor =
                ArgumentCaptor.forClass(AttemptTemplateBindingEntity.class);
        verify(bindings).saveAndFlush(captor.capture());
        return captor.getValue();
    }

    private static StoredPublication published(String mainSha) {
        PublicationSnapshot snapshot = mock(PublicationSnapshot.class);
        when(snapshot.mainSha()).thenReturn(mainSha);
        StoredPublication stored = mock(StoredPublication.class);
        when(stored.snapshot()).thenReturn(snapshot);
        return stored;
    }

    private static ReferenceSolutionEntity reference(UUID id, String templateSha, String statementHash) {
        return ReferenceSolutionEntity.builder().id(id).challengeId("challenge-1").revisionNumber(1)
                .templateCommitSha(templateSha).statementHash(statementHash).build();
    }

    private PracticalChallengeEntity challenge() {
        return challengeWith(STATEMENT);
    }

    private PracticalChallengeEntity challengeWith(String statement) {
        return PracticalChallengeEntity.builder().id("challenge-1").courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1").build())
                .repositoryUrl(REPOSITORY).versionCommitSha(SHA).sanitizedTemplateCommitSha(SHA)
                .testsVersionCommitSha(TESTS_SHA).statement(statement).creationDatetime(Instant.now())
                .version(1).build();
    }

    private PreparedTemplateBinding prepared() {
        return service.prepare(challenge(), new ResolvedBaseTemplate(REPOSITORY, SHA));
    }

    private static UnaryOperator<PreparedTemplateBinding> edit(UnaryOperator<PreparedTemplateBinding.PreparedTemplateBindingBuilder> change) {
        return prepared -> change.apply(copy(prepared)).build();
    }

    private static PreparedTemplateBinding.PreparedTemplateBindingBuilder copy(PreparedTemplateBinding source) {
        return PreparedTemplateBinding.builder().challengeId(source.getChallengeId()).courseId(source.getCourseId())
                .challengeRepository(source.getChallengeRepository())
                .challengeCommitSha(source.getChallengeCommitSha())
                .sanitizedTemplateCommitSha(source.getSanitizedTemplateCommitSha())
                .templateRepository(source.getTemplateRepository()).templateCommitSha(source.getTemplateCommitSha())
                .testsCommitSha(source.getTestsCommitSha()).statementHash(source.getStatementHash())
                .latestRevisionId(source.getLatestRevisionId()).referenceRevisionId(source.getReferenceRevisionId());
    }

    private static UnaryOperator<PreparedTemplateBinding> withCourse(String value) {
        return edit(builder -> builder.courseId(value));
    }

    private static UnaryOperator<PreparedTemplateBinding> withRepository(String value) {
        return edit(builder -> builder.challengeRepository(value));
    }

    private static UnaryOperator<PreparedTemplateBinding> withChallengeCommit(String value) {
        return edit(builder -> builder.challengeCommitSha(value));
    }

    private static UnaryOperator<PreparedTemplateBinding> withSanitized(String value) {
        return edit(builder -> builder.sanitizedTemplateCommitSha(value));
    }

    private static UnaryOperator<PreparedTemplateBinding> withTests(String value) {
        return edit(builder -> builder.testsCommitSha(value));
    }

    private static UnaryOperator<PreparedTemplateBinding> withStatementHash(String value) {
        return edit(builder -> builder.statementHash(value));
    }

    private static UnaryOperator<PreparedTemplateBinding> withLatestRevision(UUID value) {
        return edit(builder -> builder.latestRevisionId(value));
    }

    private static VerifiedTemplateSnapshot verified() {
        return new VerifiedTemplateSnapshot(SHA, "w".repeat(40), "e".repeat(40));
    }

    private static WorkspaceRepository workspace() {
        return new WorkspaceRepository("repo-1", "https://git.test/ws/attempt-1", "main", "w".repeat(40));
    }

    private static AttemptEntity attemptOf(PracticalChallengeEntity challenge, String id) {
        return AttemptEntity.builder().id(id).practicalChallenge(challenge).build();
    }

    private static AttemptEntity provisioning(PracticalChallengeEntity challenge, String claimToken) {
        return AttemptEntity.builder().id("attempt-1").practicalChallenge(challenge)
                .provisioningStatus(ProvisioningStatus.PROVISIONING).provisioningClaimToken(claimToken).build();
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
