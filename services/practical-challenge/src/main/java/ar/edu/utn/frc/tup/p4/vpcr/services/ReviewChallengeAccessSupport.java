package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeOwnership;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.CourseAccessDeniedException;

import java.util.List;

/** Applies shared course and ownership rules to VPCR authoring operations. */
public class ReviewChallengeAccessSupport {

    /** Practical challenge repository. */
    private final PracticalChallengeJpaRepository challengeRepository;

    /** Shared course membership policy. */
    private final TeachingCourseAccessPolicy teachingAccess;

    /**
     * Creates the access support.
     * @param practicalChallenges practical challenge repository
     * @param accessPolicy shared course membership policy
     */
    public ReviewChallengeAccessSupport(PracticalChallengeJpaRepository practicalChallenges,
            TeachingCourseAccessPolicy accessPolicy) {
        this.challengeRepository = practicalChallenges;
        this.teachingAccess = accessPolicy;
    }

    /**
     * Requires the caller to own the challenge and teach its course.
     * @param challengeId challenge identifier
     * @param callerId authenticated caller
     * @return the owned challenge
     */
    public PracticalChallengeEntity requireOwner(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = findChallenge(challengeId);
        requireVpcr(challenge);
        if (!ChallengeOwnership.isCreator(challenge, callerId)) {
            throw new AttemptOwnerMismatchException(
                    "The caller is not the creator of challenge " + challengeId);
        }
        requireWriteAccess(challenge, callerId);
        return challenge;
    }

    /**
     * Returns the programming language of a VPCR challenge.
     * @param challenge challenge whose type was already validated
     * @return the challenge language
     * @throws IllegalStateException when the challenge has no supported language
     */
    public ProgrammingLanguage challengeLanguage(PracticalChallengeEntity challenge) {
        return ProgrammingLanguage.fromStoredName(
                challenge.getChallengeType().getProfile().getLanguage().getName())
                .orElseThrow(() -> new IllegalStateException(
                        "The VPCR challenge has no supported language"));
    }

    /**
     * Requires the caller to be an active teacher in the challenge course.
     * @param challengeId challenge identifier
     * @param callerId authenticated caller
     */
    public void requireTeacherAccess(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = findChallenge(challengeId);
        requireVpcr(challenge);
        requireTeachingAccess(challenge, callerId);
    }

    /**
     * Requires active writing membership for a challenge. Read-only professors
     * keep their authoring read access but cannot modify the content.
     * @param challenge challenge entity
     * @param callerId authenticated caller
     */
    public void requireWriteAccess(PracticalChallengeEntity challenge, String callerId) {
        if (teachingAccess == null || !teachingAccess.isActiveWriterOf(
                callerId, challenge.getCourseCohortId())) {
            throw new CourseAccessDeniedException();
        }
    }

    /**
     * Requires active teaching membership for a challenge.
     * @param challenge challenge entity
     * @param callerId authenticated caller
     */
    public void requireTeachingAccess(PracticalChallengeEntity challenge, String callerId) {
        if (teachingAccess == null || !teachingAccess.isActiveTeacherOf(
                callerId, challenge.getCourseCohortId())) {
            throw new CourseAccessDeniedException();
        }
    }

    private void requireVpcr(PracticalChallengeEntity challenge) {
        if (challenge.getChallengeType() == null) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID,
                    "Review challenge is invalid",
                    List.of(new ReviewChallengeValidationProblem(null, "challenge_type", "is required")));
        }
        if (PracticalChallengeCatalog.typeOfId(challenge.getChallengeType().getId())
                .filter(type -> type == ChallengeType.VIRTUAL_PEER_CODE_REVIEW).isEmpty()) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID,
                    "Review challenge is invalid",
                    List.of(new ReviewChallengeValidationProblem(null, "challenge_type",
                            "must be VIRTUAL_PEER_CODE_REVIEW")));
        }
    }

    private PracticalChallengeEntity findChallenge(String challengeId) {
        if (challengeRepository == null) {
            throw new IllegalStateException("Challenge access policy is unavailable");
        }
        return challengeRepository.findById(challengeId)
                .orElseThrow(() -> new PracticalChallengeNotFoundException(challengeId));
    }
}
