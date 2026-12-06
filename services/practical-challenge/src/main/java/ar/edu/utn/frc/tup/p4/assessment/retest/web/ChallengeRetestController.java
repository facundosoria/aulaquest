package ar.edu.utn.frc.tup.p4.assessment.retest.web;

import ar.edu.utn.frc.tup.p4.assessment.retest.application.ChallengeRetestService;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.RetestCandidateQuery;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.RetestRequestCommand;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;
import ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.ConfirmRetestRequest;
import ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.CreateRetestRequest;
import ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.RetestBatchListResponse;
import ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.RetestBatchResponse;
import ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.RetestCandidatesResponse;
import ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.RetestPlanResponse;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;

import lombok.RequiredArgsConstructor;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Retest of the submitted attempts of a challenge after its professor changed the tests. The teachers of the
 * cohort of the challenge read it, and its professor or coordinator asks for it and confirms it (a challenge without
 * a cohort keeps the creator rule); a caller who cannot see the challenge, another organization and a missing
 * challenge all answer the same 404. The routes follow {@code app.regrade.enabled}: off, they do not
 * exist and answer 404.
 *
 * <p>Confirming reuses the permission of the grade adjustments, because it is what it does: it appends grade
 * revisions. Asking and reading reuse the permission of the teacher re-correction, so no new permission has
 * to be declared in the platform catalogue.
 */
@RestController
@RequestMapping("${app.api.private-path}/assessment/challenges/{challengeId}")
@ConditionalOnProperty(prefix = "app.regrade", name = "enabled", havingValue = "true")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeRetestController {

    /** Role that could do this before the permissions existed. */
    private static final String PROFESSOR = "PROFESSOR";

    /** Permission to read the retests. */
    private static final String READ_PERMISSION = "practical-challenge.regrade.read";

    /** Header that makes a repeated request answer with the same batch. */
    static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    /** Use case of the retest. */
    private final ChallengeRetestService retests;

    /**
     * Lists the submitted attempts of the challenge, saying which were graded with older tests. Without
     * parameters it answers the whole list, oldest first, as it always did. {@code page} and {@code size} cut it
     * into pages (zero-based, at most 100 a page) and add the totals; {@code sort}
     * ({@code submitted_at_asc|submitted_at_desc|student_id_asc|student_id_desc}), {@code outdated} and
     * {@code search} (student or attempt id, at most 100 characters) filter and order it, paged or not.
     * @param challengeId the challenge
     * @param page zero-based page index, or null
     * @param size page size, or null
     * @param sort the order, or null
     * @param outdated keeps only the outdated or only the current attempts, or null for both
     * @param search text to look for in the student or attempt id, or null
     * @param callerId the caller from the gateway
     * @return the submitted attempts
     */
    @RequirePerson
    @RequirePermission(value = READ_PERMISSION, legacyRoles = {PROFESSOR})
    @GetMapping("/retest-candidates")
    public ResponseEntity<RetestCandidatesResponse> candidates(@PathVariable String challengeId,
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "size", required = false) Integer size,
            @RequestParam(name = "sort", required = false) String sort,
            @RequestParam(name = "outdated", required = false) Boolean outdated,
            @RequestParam(name = "search", required = false) String search,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        RetestCandidateQuery query = RetestCandidateQuery.of(page, size, sort, outdated, search);
        if (!query.restricts()) {
            return ResponseEntity.ok(RetestCandidatesResponse.from(retests.candidates(challengeId, callerId)));
        }
        var found = retests.candidatePage(challengeId, callerId, query);
        return ResponseEntity.ok(query.paged() ? RetestCandidatesResponse.from(found)
                : RetestCandidatesResponse.from(found.content()));
    }

    /**
     * Tells what a retest of the challenge would run now: how many submissions, how many only run in the sandbox,
     * how many may need the AI evaluator and the most calls that could take, and what is left out.
     * @param challengeId the challenge
     * @param callerId the caller from the gateway
     * @return the plan
     */
    @RequirePerson
    @RequirePermission(value = READ_PERMISSION, legacyRoles = {PROFESSOR})
    @GetMapping("/retest-plan")
    public ResponseEntity<RetestPlanResponse> plan(@PathVariable String challengeId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return ResponseEntity.ok(RetestPlanResponse.from(retests.plan(challengeId, callerId)));
    }

    /**
     * Lists the retest batches of the challenge, the newest first.
     * @param challengeId the challenge
     * @param callerId the caller from the gateway
     * @return the batches, without their attempts
     */
    @RequirePerson
    @RequirePermission(value = READ_PERMISSION, legacyRoles = {PROFESSOR})
    @GetMapping("/retest-batches")
    public ResponseEntity<RetestBatchListResponse> batches(@PathVariable String challengeId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return ResponseEntity.ok(RetestBatchListResponse.from(retests.batches(challengeId, callerId)));
    }

    /**
     * Queues a retest batch.
     * @param challengeId the challenge
     * @param idempotencyKey key that makes a repeated request answer with the same batch
     * @param request the attempts and the reason
     * @param callerId the caller from the gateway
     * @return 202 with the batch, which the worker runs afterwards
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.regrade.write", legacyRoles = {PROFESSOR})
    @PostMapping("/retest-batches")
    public ResponseEntity<RetestBatchResponse> request(@PathVariable String challengeId,
            @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey,
            @RequestBody CreateRetestRequest request, @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        RetestBatch batch = retests.request(challengeId, callerId,
                new RetestRequestCommand(request.attemptIds(), request.reason(), idempotencyKey,
                        request.llmPolicy(), request.rubricMode()));
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(RetestBatchResponse.header(batch));
    }

    /**
     * Reads a batch with its summary and the outcome of each attempt.
     * @param challengeId the challenge
     * @param batchId the batch
     * @param callerId the caller from the gateway
     * @return the batch
     */
    @RequirePerson
    @RequirePermission(value = READ_PERMISSION, legacyRoles = {PROFESSOR})
    @GetMapping("/retest-batches/{batchId}")
    public ResponseEntity<RetestBatchResponse> batch(@PathVariable String challengeId, @PathVariable UUID batchId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return ResponseEntity.ok(RetestBatchResponse.from(retests.view(challengeId, batchId, callerId)));
    }

    /**
     * Authorizes the spend of the AI evaluator for the attempts graded by a plan whose AI criteria must be scored
     * again. It reuses the permission to ask for a retest, because it does not change a grade: the grade changes
     * only when the batch is confirmed.
     * @param challengeId the challenge
     * @param batchId the batch, which must have asked for the policy that scores the AI criteria again
     * @param callerId the caller from the gateway
     * @return the batch with the state of each reinference
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.regrade.write", legacyRoles = {PROFESSOR})
    @PostMapping("/retest-batches/{batchId}/authorize-ai")
    public ResponseEntity<RetestBatchResponse> authorizeAi(@PathVariable String challengeId,
            @PathVariable UUID batchId, @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return ResponseEntity.ok(RetestBatchResponse.from(retests.authorizeAi(challengeId, batchId, callerId)));
    }

    /**
     * Puts a failed attempt of the batch back in the queue, for a failure a retry can change.
     * @param challengeId the challenge
     * @param batchId the batch
     * @param attemptId the attempt of the item to run again
     * @param callerId the caller from the gateway
     * @return the batch with the item queued again
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.regrade.write", legacyRoles = {PROFESSOR})
    @PostMapping("/retest-batches/{batchId}/attempts/{attemptId}/retry")
    public ResponseEntity<RetestBatchResponse> retry(@PathVariable String challengeId, @PathVariable UUID batchId,
            @PathVariable String attemptId, @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return ResponseEntity.ok(RetestBatchResponse.from(retests.retry(challengeId, batchId, attemptId, callerId)));
    }

    /**
     * Confirms the batch.
     * @param challengeId the challenge
     * @param batchId the batch
     * @param request the attempts to leave out, may be absent
     * @param callerId the caller from the gateway
     * @return the batch with the final state of each attempt
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.grade-adjustment.write", legacyRoles = {PROFESSOR})
    @PostMapping("/retest-batches/{batchId}/confirm")
    public ResponseEntity<RetestBatchResponse> confirm(@PathVariable String challengeId,
            @PathVariable UUID batchId, @RequestBody(required = false) ConfirmRetestRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        var excluded = request == null ? null : request.excludedAttemptIds();
        return ResponseEntity.ok(RetestBatchResponse.from(retests.confirm(challengeId, batchId, callerId, excluded)));
    }
}
