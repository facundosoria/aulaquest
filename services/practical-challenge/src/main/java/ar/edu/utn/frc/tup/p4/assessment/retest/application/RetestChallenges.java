package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestCandidate;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestReasonCode;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestRubricMode;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository.CandidateRow;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * The challenge side of a retest: who may touch the challenge, which of its submitted attempts can be run
 * again and which ones a request selects. It reads facts and decides nothing about a batch.
 *
 * <p>Access follows the single rule of a practical challenge ({@link ChallengeAccessPolicy}): a teacher of the cohort
 * of the challenge may read its retests ({@link #viewable}), and a professor or coordinator of that cohort may ask
 * for, authorize, retry and confirm them ({@link #editable}). The creator has no privilege of its own inside the
 * cohort; a challenge without a cohort keeps the creator rule. Anyone else, and anyone of another organization, gets
 * the same not-found answer as for a challenge that does not exist.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class RetestChallenges {

    /** Answer source of an attempt whose files live in a repository. */
    private static final String GIT_SOURCE = "GIT";

    /** Grading evaluator of an attempt graded by the internal engine. */
    private static final String INTERNAL_EVALUATOR = "INTERNAL";

    /** Grading evaluator of an attempt owned by a global grading plan. */
    private static final String LLM_EVALUATOR = "LLM";

    /** Which baseline grades the tests of a challenge, if it owns one. */
    private enum Baseline { NONE, BUG_FIX, REFACTORING }

    /** State of a correction that ended without a grade. */
    private static final String ERROR_STATUS = "ERROR";

    /** State of a correction that is still being evaluated. */
    private static final String PARTIAL_STATUS = "PARTIAL";

    /** Revision of the automatic correction, the one an attempt has until a grade is adjusted. */
    private static final int AUTOMATIC_REVISION = 1;

    /** Challenges, read without any caller scope: this class authorizes by cohort and organization. */
    private final PracticalChallengeJpaRepository challenges;

    /** Facts of the submitted attempts. */
    private final RetestRepository retests;

    /** The access rule of a practical challenge: organization first, then the teaching role in its cohort. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Asks for the baseline of the new tests when the challenge is a bug-fixing one. */
    private final RetestBaselines baselines;

    /** Gives a first grade to an attempt that has none; null where the remote sandbox does not run. */
    private FirstGradeStarter firstGradeStarter;

    /** Publication revisions; null in a context that never publishes. */
    private PublicationStore publications;

    /** Git's zero sha, the value of an absent tests branch in a publication. */
    private static final String ZERO_SHA = "0".repeat(40);

    /**
     * Creates the component.
     * @param challengeRepository challenges
     * @param retestRepository facts of the submitted attempts
     * @param accessPolicy the access rule of a practical challenge
     * @param retestBaselines asks for the baseline of the new tests
     */
    public RetestChallenges(PracticalChallengeJpaRepository challengeRepository, RetestRepository retestRepository,
            ChallengeAccessPolicy accessPolicy, RetestBaselines retestBaselines) {
        this.challenges = challengeRepository;
        this.retests = retestRepository;
        this.challengeAccess = accessPolicy;
        this.baselines = retestBaselines;
    }

    /**
     * Wires the starter of first grades, present only where the remote sandbox runs.
     * @param starter the starter
     */
    @Autowired(required = false)
    public void setFirstGradeStarter(FirstGradeStarter starter) {
        this.firstGradeStarter = starter;
    }

    /**
     * Wires the publication revisions, absent in a context that never publishes.
     * @param store the publication store
     */
    @Autowired(required = false)
    public void setPublications(PublicationStore store) {
        this.publications = store;
    }

    /**
     * The tests a retest of the challenge runs against: those of its newest published revision, so nothing is
     * offered while the professor is still editing and a batch never runs half-edited tests; for a challenge that
     * was never published, the tests it has now.
     * @param challenge the challenge
     * @return the tests commit, or null when the challenge has none, including a published revision frozen without
     *         tests (the zero commit): the live tests are never used for a published challenge
     */
    String targetTestsSha(PracticalChallengeEntity challenge) {
        if (publications == null) {
            return challenge.getTestsVersionCommitSha();
        }
        Optional<PublicationStore.StoredPublication> latest = publications.findLatest(challenge.getId());
        if (latest.isEmpty()) {
            return challenge.getTestsVersionCommitSha();
        }
        String testsSha = latest.get().snapshot().testsSha();
        return ZERO_SHA.equals(testsSha) ? null : testsSha;
    }

    /**
     * The newest published revision of the challenge, the version a retest brings the submissions to.
     * @param challenge the challenge
     * @return its revision number, or null for a challenge that was never published
     */
    Integer publishedRevision(PracticalChallengeEntity challenge) {
        return publications == null ? null : publications.findLatest(challenge.getId())
                .map(PublicationStore.StoredPublication::revisionNumber).orElse(null);
    }

    /**
     * Reads a challenge whose retests the caller may see: a teacher of its cohort, in its organization.
     * @param challengeId the challenge
     * @param callerId the person who asks
     * @return the challenge
     * @throws RuntimeException the not-found of {@link ChallengeAccessPolicy} if it does not exist or the caller
     *         cannot see it
     */
    PracticalChallengeEntity viewable(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = load(challengeId);
        challengeAccess.requireView(challenge, callerId);
        return challenge;
    }

    /**
     * Reads a challenge whose retests the caller may ask for and confirm: a professor or coordinator of its cohort,
     * in its organization.
     * @param challengeId the challenge
     * @param callerId the person who asks
     * @return the challenge
     * @throws RuntimeException the not-found of {@link ChallengeAccessPolicy} if it does not exist or the caller
     *         cannot see it, or a {@code PracticalChallengeEditForbiddenException} if the caller may only see it
     */
    PracticalChallengeEntity editable(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = load(challengeId);
        challengeAccess.requireEdit(challenge, callerId);
        return challenge;
    }

    private PracticalChallengeEntity load(String challengeId) {
        return challenges.findByIdWithCatalog(challengeId).orElseThrow(() -> challengeAccess.missingResource(
                new PracticalChallengeNotFoundException(challengeId)));
    }

    /**
     * Asks for the baseline that grades the current tests of a bug-fixing challenge, so attempts skipped because it
     * was missing can be run when the professor asks again. It never fails the request.
     * @param challenge the challenge
     */
    void requestBaselineIfNeeded(PracticalChallengeEntity challenge) {
        baselines.requestIfNeeded(challenge);
    }

    /**
     * Lists the submitted attempts of a challenge with what decides whether each can be run again.
     * @param challenge the challenge
     * @return one candidate per submitted attempt, oldest first
     */
    List<RetestCandidate> candidates(PracticalChallengeEntity challenge) {
        String currentTests = targetTestsSha(challenge);
        Baseline baseline = BugFixGrading.isBugFixing(challenge) ? Baseline.BUG_FIX
                : RefactoringGrading.isRefactoring(challenge) ? Baseline.REFACTORING : Baseline.NONE;
        return retests.findCandidateRows(challenge.getId(), challenge.getOrganizationId(), currentTests).stream()
                .map(row -> candidateOf(row, currentTests, baseline)).toList();
    }

    /**
     * Picks the candidates a request asks for: the ones named or, when none is named, every eligible candidate
     * graded with other tests than the current ones or, when the current rubric is asked for, with another rubric.
     * @param all every candidate of the challenge
     * @param named the attempts named by the professor, or null
     * @param rubric which rubric the batch grades with
     * @return the selected candidates, in the order of {@code all}
     * @throws EvidenceAttemptNotFoundException if a named attempt is not a candidate of the challenge
     */
    static List<RetestCandidate> select(List<RetestCandidate> all, List<String> named, RetestRubricMode rubric) {
        if (named == null) {
            return all.stream().filter(candidate -> candidate.eligible() && (candidate.outdated()
                    || rubric == RetestRubricMode.CURRENT && candidate.rubricOutdated())).toList();
        }
        Set<String> wanted = new TreeSet<>(named);
        List<RetestCandidate> selected = all.stream().filter(candidate -> wanted.contains(candidate.attemptId()))
                .toList();
        if (selected.size() != wanted.size()) {
            Set<String> found = new HashSet<>();
            selected.forEach(candidate -> found.add(candidate.attemptId()));
            throw new EvidenceAttemptNotFoundException(
                    wanted.stream().filter(attemptId -> !found.contains(attemptId)).findFirst().orElseThrow());
        }
        return selected;
    }

    private RetestCandidate candidateOf(CandidateRow row, String currentTests, Baseline baseline) {
        boolean adjusted = row.adjustedRevision() != null;
        boolean first = canGetFirstGrade(row) && baseline == Baseline.NONE;
        BigDecimal quality = adjusted ? row.adjustedQuality() : row.publishedQuality();
        int revision = adjusted ? row.adjustedRevision() : first ? 0 : AUTOMATIC_REVISION;
        boolean outdated = currentTests != null && !currentTests.equals(row.testsShaUsed());
        RetestReasonCode skip = baseline != Baseline.NONE && row.publishedQuality() != null
                && !baselineReady(row, baseline) && baselineIgnoringReasons(row)
                ? RetestReasonCode.BASELINE_NOT_READY : skipReason(row, first);
        RetestGradingKind kind = row.planPinned() ? RetestGradingKind.PLAN
                : first ? RetestGradingKind.FIRST : RetestGradingKind.ENGINE;
        return new RetestCandidate(row.attemptId(), row.studentId(), row.attemptOrdinal(), row.submittedAt(), kind,
                row.courseCohortId(), row.submittedSha(), row.testsShaUsed(), quality, revision, outdated,
                skip == null, skip, row.profileChanged() && kind != RetestGradingKind.PLAN);
    }

    /**
     * Tells whether an attempt with no grade can be given its first one: the starter exists, the internal engine
     * grades it, no plan owns it, and its newest correction, if any, ended in error. A correction that is still in
     * progress is left to the ordinary pipeline. The caller excludes challenges that own a baseline.
     * @param row the facts of the attempt
     * @return true when the attempt can get its first grade
     */
    private boolean canGetFirstGrade(CandidateRow row) {
        boolean evaluatorAllowsFirstGrade = INTERNAL_EVALUATOR.equals(row.gradingEvaluator())
                || (row.planPinned() && LLM_EVALUATOR.equals(row.gradingEvaluator()));
        return firstGradeStarter != null && row.publishedQuality() == null && row.adjustedRevision() == null
                && (!row.planOwned() || row.planPinned())
                && GIT_SOURCE.equals(row.answerSource()) && evaluatorAllowsFirstGrade
                && (row.latestCorrectionStatus() == null || ERROR_STATUS.equals(row.latestCorrectionStatus()));
    }

    private static boolean baselineReady(CandidateRow row, Baseline baseline) {
        return baseline == Baseline.BUG_FIX ? row.bugFixBaselineReady() : row.refactoringBaselineReady();
    }

    /**
     * Tells whether the baseline is the only thing that stops an attempt of a challenge that owns one: the other
     * reasons, such as a grade set by a professor, keep their own answer.
     * @param row the facts of the attempt
     * @return true when no other reason applies
     */
    private static boolean baselineIgnoringReasons(CandidateRow row) {
        return !row.professorAdjusted() && GIT_SOURCE.equals(row.answerSource())
                && INTERNAL_EVALUATOR.equals(row.gradingEvaluator()) && !row.planPinned() && !row.planOwned();
    }

    private static RetestReasonCode skipReason(CandidateRow row, boolean first) {
        if (!GIT_SOURCE.equals(row.answerSource())) {
            return RetestReasonCode.NOT_A_REPOSITORY_ATTEMPT;
        }
        if (!row.planPinned() && (!INTERNAL_EVALUATOR.equals(row.gradingEvaluator()) || row.planOwned())) {
            return RetestReasonCode.UNSUPPORTED_GRADING;
        }
        if (row.professorAdjusted()) {
            return RetestReasonCode.ADJUSTED_BY_PROFESSOR;
        }
        if (row.publishedQuality() != null || first) {
            return null;
        }
        return PARTIAL_STATUS.equals(row.latestCorrectionStatus()) ? RetestReasonCode.STILL_EVALUATING
                : RetestReasonCode.NOT_GRADED;
    }
}
