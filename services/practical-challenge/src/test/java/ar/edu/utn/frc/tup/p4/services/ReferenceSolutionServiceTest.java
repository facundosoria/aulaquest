package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.dtos.ReferenceSolutionRequest;
import ar.edu.utn.frc.tup.p4.dtos.ReferenceSolutionResponse;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ReferenceSolutionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.ReferenceSolutionException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the private reference authoring use case: creator scope,
 * append-only revisions and the review fingerprints.
 */
class ReferenceSolutionServiceTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final String CALLER_ID = "professor-1";
    private static final String CO_TEACHER_ID = "professor-2";
    private static final String READ_ONLY_ID = "professor-3";
    private static final String STRANGER_ID = "professor-9";
    private static final String COHORT_ID = "cohort-1";
    private static final String COMMIT_SHA = "0123456789abcdef0123456789abcdef01234567";
    private static final String OTHER_COMMIT_SHA = "ffffffffffffffffffffffffffffffffffffffff";
    private static final String STATEMENT = "Write a function that adds two numbers.";
    private static final String REFERENCE = "public int add(int a, int b) { return a + b; }";

    private PracticalChallengeJpaRepository challenges;
    private ReferenceSolutionJpaRepository revisions;
    private ReferenceSolutionService service;
    private PracticalChallengeEntity challenge;
    private TeachingMembershipPort membership;

    @BeforeEach
    void setUp() {
        challenges = mock(PracticalChallengeJpaRepository.class);
        revisions = mock(ReferenceSolutionJpaRepository.class);
        membership = mock(TeachingMembershipPort.class);
        service = new ReferenceSolutionService(challenges, revisions,
                new ChallengeAccessPolicy(new RequestTeachingMemberships(membership)));

        challenge = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .statement(STATEMENT)
                .versionCommitSha(COMMIT_SHA)
                .userCreatorId(CALLER_ID)
                .build();
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(challenges.findByIdForReferenceUpdate(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
    }

    // --- get -----------------------------------------------------------------

    @Test
    void reportsAMissingChallengeAsNotFound() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(CHALLENGE_ID, CALLER_ID))
                .isInstanceOf(ReferenceSolutionException.class);
    }

    @Test
    void hidesACohortlessChallengeFromCallersThatAreNotTheCreator() {
        assertThatThrownBy(() -> service.get(CHALLENGE_ID, "someone-else"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void reportsAnUnconfiguredReferenceWithoutRevision() {
        when(revisions.findFirstByChallengeIdOrderByRevisionNumberDesc(CHALLENGE_ID)).thenReturn(Optional.empty());

        ReferenceSolutionResponse response = service.get(CHALLENGE_ID, CALLER_ID);

        assertThat(response.state()).isEqualTo("UNCONFIGURED");
        assertThat(response.revision()).isNull();
        assertThat(response.templateCommitSha()).isEqualTo(COMMIT_SHA);
        assertThat(response.statementHash()).isEqualTo(sha256(STATEMENT));
    }

    @Test
    void reportsAReferenceMatchingTheChallengeAsReady() {
        when(revisions.findFirstByChallengeIdOrderByRevisionNumberDesc(CHALLENGE_ID))
                .thenReturn(Optional.of(matchingRevision(1)));

        ReferenceSolutionResponse response = service.get(CHALLENGE_ID, CALLER_ID);

        assertThat(response.state()).isEqualTo("READY");
        assertThat(response.revision()).isNotNull();
        assertThat(response.revision().revisionNumber()).isEqualTo(1);
    }

    @Test
    void flagsAReferenceConfirmedAgainstAnotherTemplateCommit() {
        ReferenceSolutionEntity stale = revision(1, OTHER_COMMIT_SHA, sha256(STATEMENT));
        when(revisions.findFirstByChallengeIdOrderByRevisionNumberDesc(CHALLENGE_ID))
                .thenReturn(Optional.of(stale));

        assertThat(service.get(CHALLENGE_ID, CALLER_ID).state()).isEqualTo("REQUIRES_REVIEW");
    }

    @Test
    void flagsAReferenceConfirmedAgainstAnotherStatement() {
        ReferenceSolutionEntity stale = revision(1, COMMIT_SHA, sha256("An older statement."));
        when(revisions.findFirstByChallengeIdOrderByRevisionNumberDesc(CHALLENGE_ID))
                .thenReturn(Optional.of(stale));

        assertThat(service.get(CHALLENGE_ID, CALLER_ID).state()).isEqualTo("REQUIRES_REVIEW");
    }

    // --- confirm -------------------------------------------------------------

    @Test
    void confirmRejectsAMissingChallenge() {
        when(challenges.findByIdForReferenceUpdate(CHALLENGE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.confirm(CHALLENGE_ID, CALLER_ID, firstRevisionRequest(REFERENCE)))
                .isInstanceOf(ReferenceSolutionException.class);
    }

    @Test
    void confirmHidesACohortlessChallengeFromCallersThatAreNotTheCreator() {
        assertThatThrownBy(() -> service.confirm(CHALLENGE_ID, "someone-else", firstRevisionRequest(REFERENCE)))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void aCohortProfessorReadsAndConfirmsTheReferenceOfAnotherTeacher() {
        useCohortChallenge();
        teach(CO_TEACHER_ID, TeachingRole.PROFESSOR);
        when(revisions.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(service.get(CHALLENGE_ID, CO_TEACHER_ID).state()).isEqualTo("UNCONFIGURED");
        assertThat(service.confirm(CHALLENGE_ID, CO_TEACHER_ID, firstRevisionRequest(REFERENCE)).state())
                .isEqualTo("READY");
    }

    @Test
    void aReadOnlyTeacherOfTheCohortReadsTheReferenceButIsForbiddenToConfirm() {
        useCohortChallenge();
        teach(READ_ONLY_ID, TeachingRole.PROFESSOR_READ_ONLY);

        assertThat(service.get(CHALLENGE_ID, READ_ONLY_ID).state()).isEqualTo("UNCONFIGURED");
        assertThatThrownBy(() -> service.confirm(CHALLENGE_ID, READ_ONLY_ID, firstRevisionRequest(REFERENCE)))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
    }

    @Test
    void aStrangerToTheCohortGetsNotFoundForReadAndConfirm() {
        useCohortChallenge();

        assertThatThrownBy(() -> service.get(CHALLENGE_ID, STRANGER_ID))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> service.confirm(CHALLENGE_ID, STRANGER_ID, firstRevisionRequest(REFERENCE)))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void theCreatorLosesAccessToTheReferenceWhenItLeavesTheCohort() {
        useCohortChallenge();

        assertThatThrownBy(() -> service.get(CHALLENGE_ID, CALLER_ID))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    private void useCohortChallenge() {
        PracticalChallengeEntity cohort = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .statement(STATEMENT)
                .versionCommitSha(COMMIT_SHA)
                .userCreatorId(CALLER_ID)
                .courseCohortId(COHORT_ID)
                .build();
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(cohort));
        when(challenges.findByIdForReferenceUpdate(CHALLENGE_ID)).thenReturn(Optional.of(cohort));
    }

    private void teach(String teacherId, TeachingRole role) {
        when(membership.teachingMembershipOf(COHORT_ID, teacherId))
                .thenReturn(Optional.of(new TeachingMembership(COHORT_ID, teacherId, role)));
    }

    @Test
    void confirmRejectsANullRequest() {
        assertBadRequest(() -> service.confirm(CHALLENGE_ID, CALLER_ID, null));
    }

    @Test
    void confirmRejectsBlankContent() {
        assertBadRequest(() -> service.confirm(CHALLENGE_ID, CALLER_ID, firstRevisionRequest("   ")));
    }

    @Test
    void confirmRejectsContentWithANullCharacter() {
        assertBadRequest(() -> service.confirm(CHALLENGE_ID, CALLER_ID, firstRevisionRequest("abc\0def")));
    }

    @Test
    void confirmRejectsContentOverTheByteLimit() {
        assertBadRequest(() -> service.confirm(CHALLENGE_ID, CALLER_ID, firstRevisionRequest("a".repeat(65537))));
    }

    @Test
    void confirmRejectsMultibyteContentOverTheByteLimit() {
        assertBadRequest(() -> service.confirm(CHALLENGE_ID, CALLER_ID, firstRevisionRequest("\u00e9".repeat(40000))));
    }

    @Test
    void confirmRejectsContentThatIsNotEncodable() {
        assertBadRequest(() -> service.confirm(CHALLENGE_ID, CALLER_ID, firstRevisionRequest("\ud800")));
    }

    @Test
    void confirmAcceptsContentOfExactlyTheByteLimit() {
        when(revisions.saveAndFlush(any(ReferenceSolutionEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ReferenceSolutionResponse response = service.confirm(CHALLENGE_ID, CALLER_ID,
                firstRevisionRequest("a".repeat(65536)));

        assertThat(response.state()).isEqualTo("READY");
    }

    @Test
    void confirmRejectsAStaleBaseRevision() {
        when(revisions.findFirstByChallengeIdOrderByRevisionNumberDesc(CHALLENGE_ID))
                .thenReturn(Optional.of(matchingRevision(1)));

        ReferenceSolutionRequest request = new ReferenceSolutionRequest(
                REFERENCE, UUID.randomUUID(), COMMIT_SHA, sha256(STATEMENT));

        assertConflict(() -> service.confirm(CHALLENGE_ID, CALLER_ID, request));
    }

    @Test
    void confirmRejectsAStaleTemplateCommit() {
        ReferenceSolutionRequest request = new ReferenceSolutionRequest(
                REFERENCE, null, OTHER_COMMIT_SHA, sha256(STATEMENT));

        assertConflict(() -> service.confirm(CHALLENGE_ID, CALLER_ID, request));
    }

    @Test
    void confirmRejectsAStaleStatementHash() {
        ReferenceSolutionRequest request = new ReferenceSolutionRequest(
                REFERENCE, null, COMMIT_SHA, sha256("An older statement."));

        assertConflict(() -> service.confirm(CHALLENGE_ID, CALLER_ID, request));
    }

    @Test
    void confirmPersistsTheFirstRevisionWithDerivedHashes() {
        when(revisions.saveAndFlush(any(ReferenceSolutionEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ReferenceSolutionResponse response = service.confirm(CHALLENGE_ID, CALLER_ID, firstRevisionRequest(REFERENCE));

        ArgumentCaptor<ReferenceSolutionEntity> captor = ArgumentCaptor.forClass(ReferenceSolutionEntity.class);
        verify(revisions).saveAndFlush(captor.capture());
        ReferenceSolutionEntity saved = captor.getValue();

        assertThat(saved.getRevisionNumber()).isEqualTo(1);
        assertThat(saved.getChallengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(saved.getContent()).isEqualTo(REFERENCE);
        assertThat(saved.getContentHash()).isEqualTo(sha256(REFERENCE));
        assertThat(saved.getTemplateCommitSha()).isEqualTo(COMMIT_SHA);
        assertThat(saved.getStatementHash()).isEqualTo(sha256(STATEMENT));
        assertThat(saved.getCreatedBy()).isEqualTo(CALLER_ID);
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(response.state()).isEqualTo("READY");
        assertThat(response.revision().contentHash()).isEqualTo(sha256(REFERENCE));
    }

    @Test
    void confirmAppendsAfterThePreviousRevision() {
        ReferenceSolutionEntity previous = matchingRevision(5);
        when(revisions.findFirstByChallengeIdOrderByRevisionNumberDesc(CHALLENGE_ID))
                .thenReturn(Optional.of(previous));
        when(revisions.saveAndFlush(any(ReferenceSolutionEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ReferenceSolutionRequest request = new ReferenceSolutionRequest(
                REFERENCE, previous.getId(), COMMIT_SHA, sha256(STATEMENT));

        ReferenceSolutionResponse response = service.confirm(CHALLENGE_ID, CALLER_ID, request);

        assertThat(response.revision().revisionNumber()).isEqualTo(6);
    }

    // --- helpers -------------------------------------------------------------

    private ReferenceSolutionRequest firstRevisionRequest(String content) {
        return new ReferenceSolutionRequest(content, null, COMMIT_SHA, sha256(STATEMENT));
    }

    private ReferenceSolutionEntity matchingRevision(int number) {
        return revision(number, COMMIT_SHA, sha256(STATEMENT));
    }

    private ReferenceSolutionEntity revision(int number, String commitSha, String statementHash) {
        return ReferenceSolutionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(CHALLENGE_ID)
                .revisionNumber(number)
                .content(REFERENCE)
                .contentHash(sha256(REFERENCE))
                .templateCommitSha(commitSha)
                .statementHash(statementHash)
                .createdBy(CALLER_ID)
                .createdAt(Instant.now())
                .build();
    }

    private void assertBadRequest(org.assertj.core.api.ThrowableAssert.ThrowingCallable callable) {
        assertThatThrownBy(callable)
                .isInstanceOf(ReferenceSolutionException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST);
    }

    private void assertConflict(org.assertj.core.api.ThrowableAssert.ThrowingCallable callable) {
        assertThatThrownBy(callable)
                .isInstanceOf(ReferenceSolutionException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.CONFLICT);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
