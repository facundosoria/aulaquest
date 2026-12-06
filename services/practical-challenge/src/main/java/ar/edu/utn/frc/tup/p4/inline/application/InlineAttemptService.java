package ar.edu.utn.frc.tup.p4.inline.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActivatedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKeyValidator;
import ar.edu.utn.frc.tup.p4.inline.domain.BlankMarkers;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerPayload;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerRequest;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerSavedResponse;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineResultResponse;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineReviewResponse;
import ar.edu.utn.frc.tup.p4.parameters.OrganizationParameterReader;
import ar.edu.utn.frc.tup.p4.parameters.ParameterCatalog;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

/**
 * Use cases of an inline attempt, solved in the browser: the student reads
 * the code, autosaves the answer and submits it; the deadline job freezes it
 * with the last autosave. On the freeze, {@link InlineAttemptGrader} grades it
 * by rules and announces the quality to Motor.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CouplingBetweenObjects", "PMD.ExcessiveImports", "PMD.CommentSize", "PMD.GodClass"})
public class InlineAttemptService {

    /**
     * Freeze head source of an inline attempt closed by its deadline.
     */
    private static final String AUTOSAVE = "AUTOSAVE";

    /**
     * Attempts.
     */
    private final AttemptJpaRepository attempts;

    /**
     * Grades frozen attempts and reads their result.
     */
    private final InlineAttemptGrader grader;

    /**
     * Grading versions.
     */
    private final InlineGradingVersionService gradingVersions;

    /**
     * The atomic freeze transition.
     */
    private final AttemptFreezeService freezes;

    /**
     * Challenge titles.
     */
    private final EngineStubDataResolver engineStubResolver;

    /** Organization isolation for HTTP-backed reads and writes. */
    private OrganizationAccess organizationAccess;

    /**
     * Confirms the teaching assignment of a caller in the cohort of an attempt, for the student-data read.
     */
    private final TeachingCourseAccessPolicy teachingAccess;

    /**
     * Switch of the SQL challenges; absent when the SQL module is not wired.
     */
    @Autowired(required = false)
    private SqlFeature sqlFeature;

    /**
     * Dynamic parameters of the Backoffice, read over HTTP from the attempt organization.
     */
    private OrganizationParameterReader parameters;

    /**
     * Wires organization checks without changing isolated unit construction.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Wires the per-organization parameter reader.
     * @param parameterReader effective parameter values served by Backoffice
     */
    @Autowired(required = false)
    void setOrganizationParameterReader(OrganizationParameterReader parameterReader) {
        this.parameters = parameterReader;
    }

    private int maxWrittenAnswer(AttemptEntity attempt) {
        if (parameters == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The organization parameter is not available");
        }
        return parameters.getOrganizationInteger(attempt.getOrganizationId(), ParameterCatalog.MAX_WRITTEN_ANSWER_KEY,
                ParameterCatalog.MAX_WRITTEN_ANSWER_MIN, ParameterCatalog.MAX_WRITTEN_ANSWER_MAX);
    }

    /**
     * Reads what the student needs to solve the attempt.
     * @param attemptId the attempt id
     * @param studentId the calling student
     * @return the view of the attempt, without the answer key
     */
    @Transactional(readOnly = true)
    public InlineAttemptViewResponse view(String attemptId, String studentId) {
        return view(attemptId, studentId, false);
    }

    /**
     * Reads what the student needs to solve the attempt. An SQL exercise keeps its answer in the
     * repository when the key names the file to write, and it is solved in the desktop app, but the
     * statement, the schema, the visible dataset and the trial runs are still read here: its caller
     * allows an answer that lives outside the row. Everything else (the answer, its revision and the
     * save) stays the inline one, so the browser screen is only opened for an attempt answered in it.
     * @param attemptId the attempt id
     * @param studentId the calling student
     * @param answerMayLiveInGit whether an attempt whose answer is a repository file may be read
     * @return the view of the attempt, without the answer key
     */
    @Transactional(readOnly = true)
    public InlineAttemptViewResponse view(String attemptId, String studentId, boolean answerMayLiveInGit) {
        AttemptEntity attempt = ownedInlineAttempt(attemptId, studentId, answerMayLiveInGit);
        InlineGradingVersionEntity version = gradingVersions.find(attempt.getInlineGradingVersionId());
        AnswerKey key = gradingVersions.answerKey(version);
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        String challengeId = challenge.motorChallengeId();
        requireSqlEnabled(key.type(), challenge);
        boolean completion = key.type() == ChallengeType.CODE_COMPLETION;
        return InlineAttemptViewResponse.builder()
                .attemptId(attempt.getId())
                .challengeId(challengeId)
                .challengeType(key.type())
                .title(engineStubResolver.resolveFromBatchOrFallback(
                        engineStubResolver.resolveBatch(List.of(challengeId)), challengeId).getTitle())
                .statement(challenge.getStatement())
                .source(completion ? BlankMarkers.render(version.getSource()) : version.getSource())
                .lineCount(AnswerKeyValidator.lineCount(version.getSource()))
                .blanks(completion
                        ? List.copyOf(InlineAnswers.blankViews(key, version.getSource(), attempt.getId()))
                        : List.of())
                .answer(InlineAnswers.stored(attempt))
                .revision(attempt.currentAnswerRevision())
                .savedAt(attempt.getAnswerSavedAt())
                .status(attempt.getStatus().name())
                .deadline(attempt.getDeadline())
                .submittedAt(attempt.getSubmissionDatetime())
                .build();
    }

    /**
     * Autosaves the whole answer of an inline attempt.
     * @param attemptId the attempt id
     * @param studentId the calling student
     * @param request the answer and the revision it was edited from
     * @return the new revision
     */
    @Transactional
    public InlineAnswerSavedResponse saveAnswer(String attemptId, String studentId, InlineAnswerRequest request) {
        AttemptEntity attempt = lockedOwnedInlineAttempt(attemptId, studentId);
        requireOpen(attempt, Instant.now());
        if (request.revision() != attempt.currentAnswerRevision()) {
            throw new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_INLINE_ANSWER_STALE,
                    "The answer was saved from another copy: revision "
                    + request.revision() + " is not the current revision " + attempt.currentAnswerRevision());
        }
        InlineGradingVersionEntity version = gradingVersions.find(attempt.getInlineGradingVersionId());
        AnswerKey key = gradingVersions.answerKey(version);
        requireSqlEnabled(key.type(), attempt.getPracticalChallenge());
        InlineAnswerPayload answer = request.answer();
        InlineAnswers.validate(key, version.getSource(), answer, () -> maxWrittenAnswer(attempt));
        Instant savedAt = Instant.now();
        attempt.saveAnswer(InlineJson.write(answer), savedAt);
        attempts.save(attempt);
        return new InlineAnswerSavedResponse(attempt.currentAnswerRevision(), savedAt);
    }

    /**
     * Submits an inline attempt: freezes it with its stored answer, grades it
     * and announces the quality to Motor, in one transaction.
     * @param attemptId the attempt id
     * @param studentId the calling student
     * @return the result of the attempt
     */
    @Transactional
    public InlineResultResponse submit(String attemptId, String studentId) {
        AttemptEntity owned = lockedOwnedInlineAttempt(attemptId, studentId);
        if (owned.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new AttemptAlreadyExecutedException(attemptId);
        }
        requireSqlEnabled(inlineTypeOf(owned.getPracticalChallenge()), owned.getPracticalChallenge());
        AttemptEntity frozen = freezes.freezeInline(attemptId, null, null);
        grader.grade(frozen);
        return grader.result(frozen);
    }

    /**
     * Freezes an inline attempt whose deadline passed with its last autosave,
     * and grades it.
     * @param attemptId the attempt id
     * @param now the current moment
     * @return true when this call froze the attempt
     */
    @Transactional
    public boolean closeAtDeadline(String attemptId, Instant now) {
        try {
            AttemptEntity frozen = freezes.freezeInline(attemptId, AUTOSAVE, now);
            grader.grade(frozen);
            log.info("Inline attempt {} frozen by its deadline with its last autosave", attemptId);
            return true;
        } catch (AttemptAlreadyExecutedException alreadyFrozen) {
            return false;
        }
    }

    /**
     * Reads the result of an inline attempt, for its student or for an active
     * teacher of its cohort. The result is student data, so a coordinator is not admitted.
     * @param attemptId the attempt id
     * @param callerId the caller
     * @return the result, without the answer key
     */
    @Transactional(readOnly = true)
    public InlineResultResponse result(String attemptId, String callerId) {
        AttemptEntity attempt = attempts.findById(attemptId).orElseThrow(() -> missingAttempt(attemptId));
        requireOrganization(attempt);
        if (!AttemptOwnership.isOwner(attempt, callerId) && !isStudentDataReader(attempt, callerId)) {
            throw new AttemptOwnerMismatchException("The caller cannot read the result of attempt " + attemptId);
        }
        // The result is read the same with the answer in the row or in Git: what matters is the pinned key.
        requirePinnedKey(attempt);
        return grader.result(attempt);
    }

    /**
     * Reads the answer of an inline attempt next to its answer key, for an active teacher of its cohort.
     * It carries the answer key, so the student who owns the attempt is not admitted.
     * @param attemptId the attempt id
     * @param callerId the caller
     * @return the answer, the key and the verdict of every marked range and blank
     */
    @Transactional(readOnly = true)
    public InlineReviewResponse review(String attemptId, String callerId) {
        AttemptEntity attempt = attempts.findById(attemptId).orElseThrow(() -> missingAttempt(attemptId));
        requireOrganization(attempt);
        if (!isStudentDataReader(attempt, callerId)) {
            throw new AttemptOwnerMismatchException("The caller cannot review attempt " + attemptId);
        }
        requireAnswerInDatabase(attempt);
        InlineGradingVersionEntity version = gradingVersions.find(attempt.getInlineGradingVersionId());
        AnswerKey key = gradingVersions.answerKey(version);
        requireSqlEnabled(key.type(), attempt.getPracticalChallenge());
        return InlineReviews.of(attempt, version.getSource(), key, InlineAnswers.stored(attempt));
    }

    /**
     * Retries a frozen SQL correction against its pinned answer after Sandbox recovers. The owning student keeps
     * this explicit route; {@link PendingSqlCorrectionRetrier} is the automatic one. Recovery stays available while
     * {@code app.sql.enabled} is off on purpose: a switch turned off during an incident must not strand an answer
     * that is already frozen.
     * @param attemptId the submitted attempt
     * @param studentId the owner requesting the retry
     * @return the current result, still pending if Sandbox is unavailable
     */
    @Transactional
    public InlineResultResponse retrySqlCorrection(String attemptId, String studentId) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId)
                .orElseThrow(() -> missingAttempt(attemptId));
        requireOrganization(attempt);
        requireOwner(attempt, studentId);
        requirePinnedKey(attempt);
        if (!awaitsSqlCorrection(attempt)) {
            throw new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_INLINE_ATTEMPT_FROZEN,
                    "Only a submitted SQL attempt with pending correction can be retried");
        }
        log.info("Retrying pending SQL correction of attempt {}", attemptId);
        grader.grade(attempt);
        return grader.result(attempt);
    }

    /**
     * Lists the frozen corrections that still have no quality, oldest first, for the pending-correction sweeper.
     * @param notAfter only attempts frozen at or before this instant
     * @param limit the maximum number of ids
     * @return the attempt ids, at most the requested size
     */
    @Transactional(readOnly = true)
    public List<String> pendingCorrectionIds(Instant notAfter, int limit) {
        return attempts.findPendingInlineCorrectionIds(notAfter, PageRequest.ofSize(limit));
    }

    /**
     * Retries one frozen correction without request identity, for the pending-correction sweeper. The attempt is
     * locked and the pending state is re-checked, so a student retry that won the race is not graded twice. The
     * sweeper has no request organization and only grades the attempt it was given, against its own pinned answer.
     * @param attemptId the frozen attempt
     * @return true when the retry left a quality, false when it was no longer pending or Sandbox is still unavailable
     */
    @Transactional
    public boolean retryPendingCorrection(String attemptId) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId).orElse(null);
        if (attempt == null || !awaitsSqlCorrection(attempt)) {
            return false;
        }
        log.info("Retrying pending SQL correction of attempt {} by the bounded sweeper", attemptId);
        grader.grade(attempt);
        return attempt.getInlineQuality() != null;
    }

    private static boolean awaitsSqlCorrection(AttemptEntity attempt) {
        return attempt.getStatus() != AttemptStatus.IN_PROGRESS && attempt.getInlineQuality() == null
                && inlineTypeOf(attempt.getPracticalChallenge()) == ChallengeType.SQL_QUERY;
    }

    /**
     * Tells whether a challenge type is solved in the browser.
     * @param challenge the challenge
     * @return the inline type of the challenge, or null for a workspace one
     */
    public static ChallengeType inlineTypeOf(PracticalChallengeEntity challenge) {
        if (challenge.getChallengeType() == null) {
            return null;
        }
        return PracticalChallengeCatalog.typeOfId(challenge.getChallengeType().getId())
                .filter(ChallengeType::isInline).orElse(null);
    }

    /**
     * Reads an attempt of the caller together with its grading version.
     * @param attemptId the attempt id
     * @param studentId the calling student
     * @param mustBeOpen whether the attempt has to accept changes: not submitted and before its deadline
     * @return the attempt, its version and its answer key
     */
    @Transactional(readOnly = true)
    public InlineAttemptContext context(String attemptId, String studentId, boolean mustBeOpen) {
        AttemptEntity attempt = attempts.findById(attemptId).orElseThrow(() -> new AttemptNotFoundException(attemptId));
        requireOwner(attempt, studentId);
        requirePinnedKey(attempt);
        requireActivated(attempt);
        if (mustBeOpen) {
            requireOpen(attempt, Instant.now());
        }
        InlineGradingVersionEntity version = gradingVersions.find(attempt.getInlineGradingVersionId());
        AnswerKey key = gradingVersions.answerKey(version);
        requireSqlEnabled(key.type(), attempt.getPracticalChallenge());
        return new InlineAttemptContext(attempt, version, key);
    }

    // Every SQL challenge needs the switch: SQL_QUERY, and bug hunting or code completion written in SQL.
    private void requireSqlEnabled(ChallengeType type, PracticalChallengeEntity challenge) {
        if (sqlFeature != null && (type == ChallengeType.SQL_QUERY
                || AttemptStackLanguage.ofChallenge(challenge) == ProgrammingLanguage.SQL)) {
            sqlFeature.requireEnabled();
        }
    }

    private AttemptEntity ownedInlineAttempt(String attemptId, String studentId, boolean answerMayLiveInGit) {
        AttemptEntity attempt = attempts.findById(attemptId).orElseThrow(() -> missingAttempt(attemptId));
        requireOrganization(attempt);
        requireOwner(attempt, studentId);
        if (answerMayLiveInGit) {
            requirePinnedKey(attempt);
        } else {
            requireAnswerInDatabase(attempt);
        }
        requireActivated(attempt);
        return attempt;
    }

    private AttemptEntity lockedOwnedInlineAttempt(String attemptId, String studentId) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId)
                .orElseThrow(() -> missingAttempt(attemptId));
        requireOrganization(attempt);
        return requireOwnedInline(attempt, studentId);
    }

    private RuntimeException missingAttempt(String attemptId) {
        return organizationAccess != null && organizationAccess.isMultiOrgMode()
                ? new ResourceNotFoundException() : new AttemptNotFoundException(attemptId);
    }

    private void requireOrganization(AttemptEntity attempt) {
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
    }

    private static AttemptEntity requireOwnedInline(AttemptEntity attempt, String studentId) {
        requireOwner(attempt, studentId);
        requireAnswerInDatabase(attempt);
        requireActivated(attempt);
        return attempt;
    }

    /**
     * Refuses a browser attempt the Motor opened asynchronously and has not activated yet: its
     * statement stays hidden and its answer closed until the academic clock runs, as the data
     * plane of a workspace attempt. An attempt that never opted into the activation (the
     * synchronous opening) is never refused here.
     * @param attempt the attempt about to be read or changed
     * @throws AttemptNotActivatedException while the activation is pending
     */
    private static void requireActivated(AttemptEntity attempt) {
        if (attempt.solvedInBrowser() && attempt.awaitsActivation()) {
            throw new AttemptNotActivatedException(attempt.getId());
        }
    }

    private static void requireOwner(AttemptEntity attempt, String studentId) {
        if (!AttemptOwnership.isOwner(attempt, studentId)) {
            throw new AttemptOwnerMismatchException("The caller is not the owner of attempt " + attempt.getId());
        }
    }

    /**
     * Tells whether a caller, other than the student, may read the student data of an inline attempt: an
     * active teacher of the attempt's cohort or, for a challenge without a cohort, its creator. The owner is never
     * a reader, even when they also teach the cohort or created the challenge.
     * @param attempt the attempt
     * @param callerId the caller id
     * @return {@code true} when the caller may read the data
     */
    private boolean isStudentDataReader(AttemptEntity attempt, String callerId) {
        if (AttemptOwnership.isOwner(attempt, callerId)) {
            return false;
        }
        if (teachingAccess.isActiveTeacherOf(callerId, attempt.getCourseCohortId())) {
            return true;
        }
        String cohortId = attempt.getCourseCohortId();
        return (cohortId == null || cohortId.isBlank()) && callerId != null
                && callerId.equals(attempt.getPracticalChallenge().getUserCreatorId());
    }

    // Reading, saving and submitting the answer of the row only makes sense if the answer lives in the row.
    private static void requireAnswerInDatabase(AttemptEntity attempt) {
        if (!attempt.answersInDatabase()) {
            throw new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_INLINE,
                    "The attempt " + attempt.getId() + " is not solved in the browser");
        }
    }

    // Trying, viewing the exercise and reading the result only need the pinned key, wherever the answer comes from.
    private static void requirePinnedKey(AttemptEntity attempt) {
        if (!attempt.pinsAnswerKey()) {
            throw new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_INLINE,
                    "The attempt " + attempt.getId() + " is not corrected against an answer key");
        }
    }

    private static void requireOpen(AttemptEntity attempt, Instant now) {
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_INLINE_ATTEMPT_FROZEN, "The attempt " + attempt.getId()
                    + " is already submitted");
        }
        if (attempt.getDeadline() != null && now.isAfter(attempt.getDeadline())) {
            throw new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_INLINE_DEADLINE_PASSED, "The deadline of attempt "
                    + attempt.getId() + " has passed");
        }
    }
}
