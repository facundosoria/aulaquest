package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActivatedException;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewContentVersionJpaRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReviewContentStudentServiceTest {
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final ReviewContentVersionJpaRepository versions = mock(ReviewContentVersionJpaRepository.class);
    private final ReviewContentStudentService service = new ReviewContentStudentService(
            attempts, versions, new ObjectMapper());

    @Test
    void unrelatedStudentGetsNotFound() {
        AttemptEntity attempt = attempt("java-virtual-code-review-v1", "student-1");
        when(attempts.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(attempt));

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.findReadyContentForAttempt("attempt-1", "student-2"));

        assertEquals(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND, exception.getErrorCode());
    }

    @Test
    void unknownAttemptGetsNotFoundWithTheVpcrCode() {
        when(attempts.findByIdWithChallenge("missing")).thenReturn(Optional.empty());

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.findReadyContentForAttempt("missing", "student-1"));

        assertEquals(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND, exception.getErrorCode());
    }

    @Test
    void nonVpcrAttemptGetsNotFound() {
        AttemptEntity attempt = attempt("java-bug-hunting-v1", "student-1");
        when(attempts.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(attempt));

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.findReadyContentForAttempt("attempt-1", "student-1"));

        assertEquals(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND, exception.getErrorCode());
    }

    @Test
    void pinnedNonReadyVersionGetsNotPublished() {
        AttemptEntity attempt = attempt("java-virtual-code-review-v1", "student-1");
        UUID versionId = UUID.randomUUID();
        when(attempt.getVpcrContentVersionId()).thenReturn(versionId);
        when(attempts.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(attempt));
        when(versions.findByIdAndStatus(versionId, "READY")).thenReturn(Optional.empty());

        VpcrValidationException exception = assertThrows(VpcrValidationException.class,
                () -> service.findReadyContentForAttempt("attempt-1", "student-1"));

        assertEquals(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_PUBLISHED, exception.getErrorCode());
    }

    @Test
    void anAttemptTheMotorHasNotActivatedYetHidesItsContent() {
        AttemptEntity attempt = attempt("java-virtual-code-review-v1", "student-1");
        when(attempt.getVpcrContentVersionId()).thenReturn(UUID.randomUUID());
        when(attempt.awaitsActivation()).thenReturn(true);
        when(attempts.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(attempt));

        assertThrows(AttemptNotActivatedException.class,
                () -> service.findReadyContentForAttempt("attempt-1", "student-1"));
        org.mockito.Mockito.verifyNoInteractions(versions);
    }

    @Test
    void ownerGetsTheReadyPinnedVersionAsStudentSafeContent() {
        AttemptEntity attempt = attempt("java-virtual-code-review-v1", "student-1");
        UUID versionId = UUID.randomUUID();
        when(attempt.getVpcrContentVersionId()).thenReturn(versionId);
        when(attempts.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(attempt));
        when(versions.findByIdAndStatus(versionId, "READY")).thenReturn(Optional.of(
                readyVersion(versionId)));

        var response = service.findReadyContentForAttempt("attempt-1", "student-1").orElseThrow();

        assertEquals(versionId, response.contentVersionId());
        assertEquals("Review", response.title());
        assertEquals("JAVA", response.language());
        assertEquals(1, response.diff().files().size());
        assertEquals("src/Main.java", response.diff().files().getFirst().path());
        assertEquals(java.util.List.of("BLOCKER", "MAJOR", "MINOR", "SUGGESTION"),
                response.severityScale());
    }

    private ReviewContentVersionEntity readyVersion(UUID versionId) {
        String diff;
        try {
            diff = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                    new ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffService().diff(java.util.List.of(
                            new ar.edu.utn.frc.tup.p4.vpcr.diff.DiffInput("src/Main.java",
                                    "one\ntwo\n", "one\nchanged\n"))));
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new IllegalStateException(exception);
        }
        return ReviewContentVersionEntity.builder().id(versionId)
                .content(ReviewChallengeEntity.builder().id(UUID.randomUUID())
                        .challengeId("challenge-1").title("Review").description("Statement")
                        .diff(diff).versionNumber(1).status("READY").build())
                .versionNumber(1).status("READY").title("Review").statement("Find the issue")
                .language("JAVA").prNumber(1).prTitle("PR")
                .prDescription("Description").prAuthor("Author").prState("OPEN")
                .prHeadBranch("feature").prBaseBranch("main").diff(diff).build();
    }

    private AttemptEntity attempt(String typeId, String studentId) {
        AttemptEntity attempt = mock(AttemptEntity.class);
        PracticalChallengeEntity challenge = mock(PracticalChallengeEntity.class);
        ChallengeTypeEntity type = mock(ChallengeTypeEntity.class);
        when(attempt.getStudentId()).thenReturn(studentId);
        when(attempt.getPracticalChallenge()).thenReturn(challenge);
        when(challenge.getChallengeType()).thenReturn(type);
        when(type.getId()).thenReturn(typeId);
        return attempt;
    }
}
