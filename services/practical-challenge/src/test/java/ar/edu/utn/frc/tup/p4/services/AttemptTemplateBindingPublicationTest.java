package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * An attempt of a published challenge starts from the publication revision it was opened on and from nothing
 * else: a professor editing the challenge neither reaches the student nor blocks the attempt.
 */
@ExtendWith(MockitoExtension.class)
class AttemptTemplateBindingPublicationTest {

    private static final String REPOSITORY = "https://git.test/org/challenge-template";
    private static final String FROZEN_MAIN = "a".repeat(40);
    private static final String MOVED_MAIN = "c".repeat(40);
    private static final String FROZEN_TESTS = "b".repeat(40);
    private static final String EDITED_TESTS = "9".repeat(40);

    @Mock
    private BugFixBaselineService bugFixBaselines;
    @Mock
    private PracticalChallengeJpaRepository challenges;
    @Mock
    private ReferenceSolutionJpaRepository references;
    @Mock
    private AttemptJpaRepository attempts;
    @Mock
    private AttemptTemplateBindingJpaRepository bindings;
    @Mock
    private EvaluationRubricService rubrics;
    @Mock
    private PublicationStore publications;

    private AttemptTemplateBindingService service;

    @BeforeEach
    void setUp() {
        service = new AttemptTemplateBindingService(bugFixBaselines, challenges, references, attempts, bindings,
                rubrics);
        service.setPublications(publications);
    }

    @Test
    void aChallengeNeverPublishedBindsAsBefore() {
        when(publications.findLatest("challenge-1")).thenReturn(Optional.empty());

        PreparedTemplateBinding prepared = service.prepare(challenge(MOVED_MAIN), template(MOVED_MAIN));

        assertThat(prepared.getChallengeCommitSha()).isEqualTo(MOVED_MAIN);
    }

    @Test
    void aPublishedChallengeBindsWhileMainIsStillTheFrozenOne() {
        publish(FROZEN_MAIN);

        PreparedTemplateBinding prepared = service.prepare(challenge(FROZEN_MAIN), template(FROZEN_MAIN));

        assertThat(prepared.getChallengeCommitSha()).isEqualTo(FROZEN_MAIN);
    }

    @Test
    void aPublishedChallengeBeingEditedIsBuiltFromItsRevisionNotFromTheEdit() {
        PublicationSnapshot snapshot = publish(FROZEN_MAIN);
        PracticalChallengeEntity editing = challenge(MOVED_MAIN);
        editing.recordTestsVersionCommitSha(EDITED_TESTS);

        PreparedTemplateBinding prepared = service.prepare(editing, template(FROZEN_MAIN));

        assertThat(prepared.isFromRevision()).isTrue();
        assertThat(prepared.getChallengeCommitSha()).isEqualTo(FROZEN_MAIN);
        assertThat(prepared.getSanitizedTemplateCommitSha()).isEqualTo(FROZEN_MAIN);
        assertThat(prepared.getTestsCommitSha()).isEqualTo(FROZEN_TESTS);
        assertThat(prepared.getPublicationId()).isEqualTo(snapshot.publicationId());
    }

    @Test
    void aRevisionAttemptIsNotBuiltFromTheEditedCommits() {
        publish(FROZEN_MAIN);

        assertThatThrownBy(() -> service.prepare(challenge(MOVED_MAIN), template(MOVED_MAIN)))
                .isInstanceOf(ChallengeTemplateNotReadyException.class)
                .hasMessageContaining("certified");
        verifyNoInteractions(references);
    }

    @Test
    void aRevisionAttemptIsBoundEvenIfTheProfessorKeepsEditingMeanwhile() {
        PublicationSnapshot snapshot = publish(FROZEN_MAIN);
        PreparedTemplateBinding prepared = service.prepare(challenge(MOVED_MAIN), template(FROZEN_MAIN));
        PracticalChallengeEntity editedAgain = challenge("8".repeat(40));
        editedAgain.recordTestsVersionCommitSha(EDITED_TESTS);

        service.persist(persistable(editedAgain), prepared, verified(FROZEN_MAIN));

        AttemptTemplateBindingEntity saved = savedBinding();
        assertThat(saved.getPublicationId()).isEqualTo(snapshot.publicationId());
        assertThat(saved.getTemplateCommitSha()).isEqualTo(FROZEN_MAIN);
    }

    @Test
    void anAttemptOpenedOnAnOlderRevisionIsBuiltFromThatRevision() {
        PublicationSnapshot older = snapshot(FROZEN_MAIN);
        PublicationSnapshot newer = publish(MOVED_MAIN);
        when(publications.findByPublicationId("challenge-1", older.publicationId())).thenReturn(
                Optional.of(new StoredPublication("op-0", "fp", older, Instant.now())));
        PracticalChallengeEntity current = challenge(MOVED_MAIN);

        AttemptTemplateBindingService.AttemptTemplateSource source =
                service.sourceFor(current, older.publicationId());
        PreparedTemplateBinding prepared = service.prepare(current, template(FROZEN_MAIN), source);

        assertThat(prepared.getChallengeCommitSha()).isEqualTo(FROZEN_MAIN);
        assertThat(prepared.getPublicationId()).isEqualTo(older.publicationId()).isNotEqualTo(newer.publicationId());
    }

    @Test
    void aRevisionThatDoesNotExistForTheChallengeIsRefused() {
        publish(FROZEN_MAIN);
        UUID unknown = UUID.randomUUID();
        when(publications.findByPublicationId("challenge-1", unknown)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.sourceFor(challenge(FROZEN_MAIN), unknown))
                .isInstanceOf(ChallengeTemplateNotReadyException.class)
                .hasMessageContaining("does not exist");
    }

    @Test
    void theRecheckInsideTheTransactionRefusesAMainThatMovedAfterPrepare() {
        when(publications.findLatest("challenge-1")).thenReturn(Optional.empty());
        PracticalChallengeEntity current = challenge(MOVED_MAIN);
        PreparedTemplateBinding prepared = service.prepare(current, template(MOVED_MAIN));
        publish(FROZEN_MAIN);
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(current));
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").practicalChallenge(current).build();

        assertThatThrownBy(() -> service.persist(attempt, prepared, null))
                .isInstanceOf(ChallengeTemplateNotReadyException.class)
                .hasMessageContaining("published");
    }

    @Test
    void anAttemptBoundToAPublishedChallengeKeepsTheFrozenPublicationIdentity() {
        PublicationSnapshot snapshot = publish(FROZEN_MAIN);
        PracticalChallengeEntity current = challenge(FROZEN_MAIN);
        PreparedTemplateBinding prepared = service.prepare(current, template(FROZEN_MAIN));

        service.persist(persistable(current), prepared, verified(FROZEN_MAIN));

        AttemptTemplateBindingEntity saved = savedBinding();
        assertThat(saved.getPublicationId()).isEqualTo(snapshot.publicationId());
        assertThat(saved.getPublicationRevision()).isEqualTo(snapshot.revision());
    }

    @Test
    void anAttemptOnAChallengeNeverPublishedKeepsNoPublicationIdentity() {
        when(publications.findLatest("challenge-1")).thenReturn(Optional.empty());
        PracticalChallengeEntity current = challenge(MOVED_MAIN);
        PreparedTemplateBinding prepared = service.prepare(current, template(MOVED_MAIN));

        service.persist(persistable(current), prepared, verified(MOVED_MAIN));

        AttemptTemplateBindingEntity saved = savedBinding();
        assertThat(saved.getPublicationId()).isNull();
        assertThat(saved.getPublicationRevision()).isNull();
    }

    @Test
    void anAttemptInAContextWithoutTheStoreKeepsNoPublicationIdentity() {
        service.setPublications(null);
        PracticalChallengeEntity current = challenge(MOVED_MAIN);
        PreparedTemplateBinding prepared = service.prepare(current, template(MOVED_MAIN));

        service.persist(persistable(current), prepared, verified(MOVED_MAIN));

        assertThat(savedBinding().getPublicationId()).isNull();
    }

    @Test
    void theAsynchronousCompletionPinsTheSameFrozenIdentity() {
        PublicationSnapshot snapshot = publish(FROZEN_MAIN);
        PracticalChallengeEntity current = challenge(FROZEN_MAIN);
        PreparedTemplateBinding prepared = service.prepare(current, template(FROZEN_MAIN));
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").practicalChallenge(current)
                .provisioningStatus(ProvisioningStatus.PROVISIONING).provisioningClaimToken("claim").build();
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(current));
        when(references.findFirstByChallengeIdOrderByRevisionNumberDesc("challenge-1")).thenReturn(Optional.empty());
        when(attempts.findByIdForUpdate("attempt-1")).thenReturn(Optional.of(attempt));
        when(attempts.saveAndFlush(any(AttemptEntity.class))).thenAnswer(call -> call.getArgument(0));

        service.completeProvisioning("attempt-1", prepared, verified(FROZEN_MAIN),
                new WorkspaceRepository("w", "https://git.test/org/ws", "main", "1".repeat(40)), "claim");

        assertThat(savedBinding().getPublicationId()).isEqualTo(snapshot.publicationId());
    }

    private AttemptTemplateBindingEntity savedBinding() {
        ArgumentCaptor<AttemptTemplateBindingEntity> captor =
                ArgumentCaptor.forClass(AttemptTemplateBindingEntity.class);
        verify(bindings).saveAndFlush(captor.capture());
        return captor.getValue();
    }

    private AttemptEntity persistable(PracticalChallengeEntity current) {
        when(challenges.findByIdForReferenceUpdate("challenge-1")).thenReturn(Optional.of(current));
        when(references.findFirstByChallengeIdOrderByRevisionNumberDesc("challenge-1")).thenReturn(Optional.empty());
        when(attempts.existsById("attempt-1")).thenReturn(false);
        when(attempts.saveAndFlush(any(AttemptEntity.class))).thenAnswer(call -> call.getArgument(0));
        return AttemptEntity.builder().id("attempt-1").practicalChallenge(current).build();
    }

    private static VerifiedTemplateSnapshot verified(String templateSha) {
        return new VerifiedTemplateSnapshot(templateSha, "1".repeat(40), "2".repeat(40));
    }

    private PublicationSnapshot publish(String mainSha) {
        PublicationSnapshot snapshot = snapshot(mainSha);
        lenient().when(publications.findLatest("challenge-1")).thenReturn(
                Optional.of(new StoredPublication("op-1", "fp", snapshot, Instant.now())));
        return snapshot;
    }

    private static PublicationSnapshot snapshot(String mainSha) {
        return new PublicationSnapshot("challenge-1", "draft-1", mainSha, FROZEN_TESTS, UUID.randomUUID(),
                "d".repeat(64), "e".repeat(64), "f".repeat(64), List.of(), mainSha.substring(0, 1).repeat(64));
    }

    private static ResolvedBaseTemplate template(String sha) {
        return new ResolvedBaseTemplate(REPOSITORY, sha);
    }

    private static PracticalChallengeEntity challenge(String sha) {
        return PracticalChallengeEntity.builder()
                .id("challenge-1")
                .courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1").build())
                .repositoryUrl(REPOSITORY)
                .versionCommitSha(sha)
                .sanitizedTemplateCommitSha(sha)
                .testsVersionCommitSha(FROZEN_TESTS)
                .statement("statement")
                .creationDatetime(Instant.now())
                .version(1)
                .build();
    }
}
