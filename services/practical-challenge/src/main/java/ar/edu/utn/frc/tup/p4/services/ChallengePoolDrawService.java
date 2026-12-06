package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ChallengePoolDrawEntity;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.entities.ChallengePoolDrawKey;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengePoolDrawJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;

/**
 * Draws the variant row a new practical attempt is bound to.
 *
 * <p>Motor opens an attempt with the Motor id of a challenge (the id of its pool base). When that
 * challenge has several ready variant rows in the same cohort and of the same type, one of them is
 * drawn at random, preferring the variants the student has not attempted yet. The rows are tried
 * in that preference order, and the first one whose authoring content is complete is drawn. A
 * bug-fixing or refactoring row is drawn only when its baseline is ready for its current commits;
 * a row with no baseline at all gets its baseline requested again, without failing the draw. A
 * challenge with a single ready row, a Sokoban challenge, or a request for a variant by its own row
 * id is never drawn: the requested row is returned as it is.
 *
 * <p>The draw is balanced: within each group (not attempted yet, attempted) the variant drawn to
 * the fewest students comes first, and ties are broken at random. The count is per student, so a
 * student counts once per variant, and it is read from {@code challenge_pool_draws} (V112) inside
 * the draw transaction, under the pool base lock, not from the attempts. Two students that open an
 * attempt at the same time therefore see each other's draw. Each draw is recorded when its row is
 * chosen, so a draw whose attempt fails to start afterwards still counts. Not having attempted a
 * variant takes precedence over the balance: a variant the student has not seen comes first even
 * when it is more drawn overall.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ChallengePoolDrawService {

    /** Service logger. */
    private static final Logger LOG = LoggerFactory.getLogger(ChallengePoolDrawService.class);

    /** Source of the draw. */
    private final PracticalChallengeJpaRepository challenges;

    /** Attempts, used to tell which variants the student has already seen. */
    private final AttemptJpaRepository attempts;

    /** Draws recorded per variant and student, used to balance the draw and to record it. */
    private final ChallengePoolDrawJpaRepository draws;

    /** Completeness check of the candidates, resolved on use to avoid a bean cycle. */
    private final ObjectProvider<WorkspaceService> workspace;

    /** Readiness of the bug-fixing baselines, resolved on use to avoid a bean cycle. */
    private final ObjectProvider<BugFixBaselineService> bugFixBaselines;

    /** Readiness of the refactoring baselines, resolved on use to avoid a bean cycle. */
    private final ObjectProvider<RefactoringBaselineService> refactoringBaselines;

    /** Source of randomness of the draw. */
    private final RandomGenerator random;

    /** Transaction boundary for the locked selection and draw record. */
    private final TransactionTemplate transactionTemplate;

    /**
     * Creates the service with a cryptographically strong source of randomness.
     * @param challengeRepository the practical challenge repository
     * @param attemptRepository the attempt repository
     * @param drawRepository the repository of the recorded draws
     * @param workspaceProvider the provider of the completeness check of the candidates
     * @param bugFixProvider the provider of the bug-fixing baselines
     * @param refactoringProvider the provider of the refactoring baselines
     * @param transactionManager the transaction manager
     */
    @Autowired
    public ChallengePoolDrawService(PracticalChallengeJpaRepository challengeRepository,
            AttemptJpaRepository attemptRepository, ChallengePoolDrawJpaRepository drawRepository,
            ObjectProvider<WorkspaceService> workspaceProvider,
            ObjectProvider<BugFixBaselineService> bugFixProvider,
            ObjectProvider<RefactoringBaselineService> refactoringProvider,
            PlatformTransactionManager transactionManager) {
        this(challengeRepository, attemptRepository, drawRepository, workspaceProvider, bugFixProvider,
                refactoringProvider, transactionManager, new SecureRandom());
    }

    /**
     * Creates the service with the given source of randomness, so tests can fix the draw.
     * @param challengeRepository the practical challenge repository
     * @param attemptRepository the attempt repository
     * @param drawRepository the repository of the recorded draws
     * @param workspaceProvider the provider of the completeness check of the candidates
     * @param bugFixProvider the provider of the bug-fixing baselines
     * @param refactoringProvider the provider of the refactoring baselines
     * @param transactionManager the transaction manager
     * @param randomSource the source of randomness
     */
    ChallengePoolDrawService(PracticalChallengeJpaRepository challengeRepository,
            AttemptJpaRepository attemptRepository, ChallengePoolDrawJpaRepository drawRepository,
            ObjectProvider<WorkspaceService> workspaceProvider,
            ObjectProvider<BugFixBaselineService> bugFixProvider,
            ObjectProvider<RefactoringBaselineService> refactoringProvider,
            PlatformTransactionManager transactionManager, RandomGenerator randomSource) {
        this.challenges = challengeRepository;
        this.attempts = attemptRepository;
        this.draws = drawRepository;
        this.workspace = workspaceProvider;
        this.bugFixBaselines = bugFixProvider;
        this.refactoringBaselines = refactoringProvider;
        this.random = randomSource;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * Result of a draw.
     * @param variant the row the attempt is bound to
     * @param motorChallengeId the Motor challenge id that was requested
     * @param poolRevision the sorted, comma-separated ids of every READY row of the pool the draw
     *                     picked from, complete or not, or {@code null} when no draw was recorded
     */
    public record Draw(PracticalChallengeEntity variant, String motorChallengeId, String poolRevision) {
    }

    /**
     * Draws the variant row of a new attempt. The base row of the pool is locked for the rest of
     * the transaction, so concurrent draws of the same challenge are serialized. The chosen row is
     * recorded for the student in the same transaction, unless the student is unknown.
     * @param requested the challenge row the request named
     * @param studentId the student who opens the attempt
     * @return the row the attempt is bound to, with the draw record
     */
    public Draw draw(PracticalChallengeEntity requested, String studentId) {
        String motorId = requested.motorChallengeId();
        if (!requested.isPoolBase() || isSokoban(requested)) {
            return new Draw(requested, motorId, null);
        }
        List<PracticalChallengeEntity> candidates = candidatesOf(requested);
        if (candidates.isEmpty()) {
            return new Draw(requested, motorId, null);
        }
        if (candidates.size() == 1 && Objects.equals(candidates.get(0).getId(), requested.getId())) {
            return new Draw(requested, motorId, null);
        }
        WorkspaceService content = workspace.getObject();
        Set<String> eligibleIds = candidates.stream()
                .filter(candidate -> baselineReady(candidate) && content.isContentComplete(candidate.getId()))
                .map(PracticalChallengeEntity::getId)
                .collect(Collectors.toSet());
        if (eligibleIds.isEmpty()) {
            return new Draw(requested, motorId, null);
        }
        return transactionTemplate.execute(status -> {
            PracticalChallengeEntity base = challenges.findByIdForUpdate(requested.getId()).orElse(requested);
            List<PracticalChallengeEntity> refreshed = candidatesOf(base);
            String revision = refreshed.stream().map(PracticalChallengeEntity::getId).sorted()
                    .collect(Collectors.joining(","));
            List<PracticalChallengeEntity> eligible = refreshed.stream()
                    .filter(candidate -> eligibleIds.contains(candidate.getId())).toList();
            if (eligible.isEmpty()) {
                return new Draw(requested, motorId, null);
            }
            Map<String, Long> counts = drawCounts(eligible);
            PracticalChallengeEntity candidate = preferenceOrder(eligible, studentId, counts).get(0);
            recordDraw(candidate.getId(), motorId, studentId);
            return new Draw(candidate, motorId, revision);
        });
    }

    /**
     * Lists the READY rows of a pool that a student could be drawn to, the pool base included.
     * @param base the pool base row
     * @return the eligible rows, ordered by id
     */
    private List<PracticalChallengeEntity> candidatesOf(PracticalChallengeEntity base) {
        if (base.getCourseCohortId() == null || base.getChallengeType() == null) {
            return List.of();
        }
        return challenges.findPoolCandidates(base.motorChallengeId(), base.getCourseCohortId(),
                base.getChallengeType().getId(), ProvisioningStatus.READY, base.getOrganizationId());
    }

    /**
     * Counts the students each candidate has been drawn to. A candidate without draws is absent
     * from the map, which means zero.
     * @param candidates the eligible rows
     * @return the draw count of each candidate that has one
     */
    private Map<String, Long> drawCounts(List<PracticalChallengeEntity> candidates) {
        List<String> ids = candidates.stream().map(PracticalChallengeEntity::getId).toList();
        Map<String, Long> counts = new HashMap<>();
        for (Object[] row : draws.countByVariantIds(ids)) {
            counts.put((String) row[0], (Long) row[1]);
        }
        return counts;
    }

    /**
     * Orders the candidates by preference: the rows the student has not attempted yet come first,
     * and each group is ordered by ascending draw count. Ties are in uniformly random order: the
     * groups are shuffled first and then stably sorted by count.
     * @param candidates the eligible rows
     * @param studentId the student who opens the attempt
     * @param counts the draw count of each candidate, zero when absent
     * @return the rows, most preferred first
     */
    private List<PracticalChallengeEntity> preferenceOrder(List<PracticalChallengeEntity> candidates,
            String studentId, Map<String, Long> counts) {
        Set<String> seen = seenBy(candidates, studentId);
        List<PracticalChallengeEntity> unseen = new ArrayList<>();
        List<PracticalChallengeEntity> attempted = new ArrayList<>();
        for (PracticalChallengeEntity candidate : candidates) {
            if (seen.contains(candidate.getId())) {
                attempted.add(candidate);
            } else {
                unseen.add(candidate);
            }
        }
        shuffle(unseen);
        shuffle(attempted);
        Comparator<PracticalChallengeEntity> leastDrawn =
                Comparator.comparingLong(candidate -> counts.getOrDefault(candidate.getId(), 0L));
        unseen.sort(leastDrawn);
        attempted.sort(leastDrawn);
        unseen.addAll(attempted);
        return unseen;
    }

    /**
     * Shuffles a list in place with the Fisher-Yates method, drawing from the injected source.
     * @param rows the list to shuffle
     */
    private void shuffle(List<PracticalChallengeEntity> rows) {
        for (int i = rows.size() - 1; i > 0; i--) {
            Collections.swap(rows, i, random.nextInt(i + 1));
        }
    }

    /**
     * Tells whether a candidate may be drawn with respect to its baseline. A bug-fixing or
     * refactoring row is drawn only when its baseline is ready for its current commits. A row with
     * no baseline at all gets one requested again. Any other type, inline ones included, is never
     * skipped here.
     * @param candidate the eligible row
     * @return {@code false} when the row must be skipped
     */
    private boolean baselineReady(PracticalChallengeEntity candidate) {
        BugFixBaselineService bugFix = bugFixBaselines.getIfAvailable();
        if (bugFix != null && BugFixGrading.isBugFixing(candidate) && !bugFix.isReady(candidate)) {
            if (!bugFix.hasRun(candidate.getId())) {
                requestBaselineAgain(candidate.getId(), () -> bugFix.requestFor(candidate.getId()));
            }
            return false;
        }
        RefactoringBaselineService refactoring = refactoringBaselines.getIfAvailable();
        if (refactoring != null && RefactoringGrading.isRefactoring(candidate)
                && !refactoring.isReady(candidate)) {
            if (!refactoring.hasRun(candidate.getId())) {
                requestBaselineAgain(candidate.getId(), () -> refactoring.requestFor(candidate.getId()));
            }
            return false;
        }
        return true;
    }

    /**
     * Asks again for the baselines of a candidate that has none, the same request a saved template makes.
     * Inside the draw transaction the request waits until that transaction commits: the request opens its
     * own transaction, which would wait on the pool base lock the draw holds when the candidate is the base.
     * A failure is logged and never fails the draw.
     * @param challengeId the candidate
     * @param request the request of the baseline service of its type
     */
    private static void requestBaselineAgain(String challengeId, Runnable request) {
        Runnable guarded = () -> {
            try {
                request.run();
            } catch (RuntimeException failure) {
                LOG.warn("The baselines of challenge {} could not be requested again: {}", challengeId,
                        failure.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    guarded.run();
                }
            });
        } else {
            guarded.run();
        }
    }

    /**
     * Records that a variant was drawn to a student, once per student. A student without an id is
     * not recorded. The caller holds the pool base lock, so the check and the insert do not race.
     * @param variantId the chosen row
     * @param motorId the Motor challenge id of the pool
     * @param studentId the student, or {@code null}
     */
    private void recordDraw(String variantId, String motorId, String studentId) {
        if (studentId == null || draws.existsByKeyVariantIdAndKeyStudentId(variantId, studentId)) {
            return;
        }
        draws.save(new ChallengePoolDrawEntity(new ChallengePoolDrawKey(variantId, studentId), motorId,
                Instant.now()));
    }

    /**
     * Collects the candidate rows the student already has a counted attempt on. An attempt that
     * ended FAILED does not count.
     * @param candidates the eligible rows
     * @param studentId the student
     * @return the ids of the rows the student has seen
     */
    private Set<String> seenBy(List<PracticalChallengeEntity> candidates, String studentId) {
        if (studentId == null) {
            return Set.of();
        }
        List<String> ids = candidates.stream().map(PracticalChallengeEntity::getId).toList();
        return new HashSet<>(attempts.findAttemptedChallengeIds(studentId, ids, ProvisioningStatus.FAILED));
    }

    /**
     * Tells whether a challenge is a Sokoban one, which is never drawn.
     * @param challenge the challenge row
     * @return {@code true} for the Sokoban code gates type
     */
    private static boolean isSokoban(PracticalChallengeEntity challenge) {
        return challenge.getChallengeType() != null
                && Objects.equals(PracticalChallengeCatalog.typeOfId(challenge.getChallengeType().getId())
                        .orElse(null), ChallengeType.SOKOBAN_CODE_GATES);
    }
}
