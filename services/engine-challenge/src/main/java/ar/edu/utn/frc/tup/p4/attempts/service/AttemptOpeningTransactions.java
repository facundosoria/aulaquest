package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengePublicationRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.error.ActiveAttemptExistsException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptAlreadyClosedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOutsideWindowException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptsExhaustedException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptAvailabilityWindow;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptOpeningKind;
import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptTarget;
import ar.edu.utn.frc.tup.p4.attempts.model.OpeningOverrides;
import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.challenges.service.PublicationRevisionGate;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAiClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ReservedItem;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeDepletionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeDepletionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Owns the short persistence transactions used by attempt opening. */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
@Component
public class AttemptOpeningTransactions {
    /** Identifies the opening phase that refused an unconfirmed challenge. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptOpeningTransactions.class);
    /** Cancellation detail for an attempt whose deadline passed before it could start. */
    private static final String ACTIVATION_DEADLINE_PASSED = "ATTEMPT_DEADLINE_PASSED_BEFORE_ACTIVATION";
    /** Maximum persisted node difficulty key length. */
    private static final int MAX_NODE_DIFFICULTY_LENGTH = 50;
    /** Excluded id for an approval lookup made before any attempt exists. */
    private static final UUID NO_ATTEMPT = new UUID(0L, 0L);

    /** Challenge availability and current version. */
    private final ChallengeRepository challenges;
    /** Current academic version resolver. */
    private final AcademicVersions versions;
    /** Attempt persistence. */
    private final AttemptRepository attempts;
    /** Content confirmation state. */
    private final ContentConfirmation content;
    /** Attempt deadline snapshot and timeout alarm. */
    private final AttemptExpirationScheduler expiration;
    /** Opening rules configured on the challenge. */
    private final AttemptOpeningRules openingRules;
    /** Practical publication freeze check, injected as required: an opening never runs without it. */
    private PublicationRevisionGate publicationRevision;
    /** Life depletions a recovery opening links to. */
    private AttemptLifeDepletionRepository lifeDepletions;
    /** Retry penalty facts frozen when a NORMAL attempt opens. */
    private XpPenaltySourceRecorder penaltySources;
    /** Courses AI client verifying cohort-level AI permission. */
    private CourseAiClient courseAiClient;
    /** Same-transaction cancellation of an attempt that cannot start. */
    private AttemptExceptionalClosure closures;
    /** Same-transaction publication of attempt status-change refresh events. */
    private AttemptClosureOutbox statusEvents;
    /** Transaction boundary for each persistence operation. */
    private final TransactionTemplate transactions;
    /** Clock used for timestamps and deadline timezone conversion. */
    private Clock clock = Clock.systemDefaultZone();
    /** Whether node-level AI decisions override the pinned version. */
    private boolean nodeAiOverride = true;
    /** Whether node-level item decisions override the pinned version. */
    private boolean nodeItemOverride = true;

    /** Creates the persistence operations.
     * @param challengeRepository challenge persistence
     * @param academicVersions current version resolver
     * @param attemptRepository attempt persistence
     * @param contentConfirmation content receipt capability
     * @param expirationScheduler attempt deadline and timeout alarm
     * @param attemptOpeningRules opening rules configured on the challenge
     * @param transactionManager transaction manager
     */
    public AttemptOpeningTransactions(
            ChallengeRepository challengeRepository,
            AcademicVersions academicVersions,
            AttemptRepository attemptRepository,
            ContentConfirmation contentConfirmation,
            AttemptExpirationScheduler expirationScheduler,
            AttemptOpeningRules attemptOpeningRules,
            PlatformTransactionManager transactionManager) {
        challenges = challengeRepository;
        versions = academicVersions;
        attempts = attemptRepository;
        content = contentConfirmation;
        expiration = expirationScheduler;
        openingRules = attemptOpeningRules;
        transactions = new TransactionTemplate(transactionManager);
    }

    /** Sets the Courses AI client used to verify cohort-level AI permissions.
     * @param aiClient Courses AI client
     */
    @Autowired(required = false)
    public void setCourseAiClient(CourseAiClient aiClient) {
        this.courseAiClient = aiClient;
    }

    /** Sets the practical publication freeze check.
     * Required, not optional: the constructor already takes the maximum number of collaborators the
     * repository allows, so the gate joins through the same required setter as the closure capability.
     * @param gate gate that refuses attempts on practical challenges without a usable freeze
     */
    @Autowired
    public void setPublicationRevisionGate(PublicationRevisionGate gate) {
        this.publicationRevision = gate;
    }

    /** Sets the life depletion lookup that links a recovery to the loss that required it.
     * @param depletionRepository recorded life depletions
     */
    @Autowired
    public void setLifeDepletions(AttemptLifeDepletionRepository depletionRepository) {
        this.lifeDepletions = depletionRepository;
    }

    /** Sets the recorder that freezes the retry penalty facts of a NORMAL opening.
     * @param recorder retry penalty source recorder
     */
    @Autowired
    public void setPenaltySources(XpPenaltySourceRecorder recorder) {
        this.penaltySources = recorder;
    }

    /** Sets the same-transaction cancellation capability.
     * @param exceptionalClosure cancellation of an attempt that cannot start
     */
    @Autowired
    public void setExceptionalClosure(AttemptExceptionalClosure exceptionalClosure) {
        closures = exceptionalClosure;
    }

    /** Sets the same-transaction status-change outbox writer.
     * @param attemptStatusEvents outbox writer for attempt status changes
     */
    @Autowired
    public void setStatusEvents(AttemptClosureOutbox attemptStatusEvents) {
        statusEvents = attemptStatusEvents;
    }

    /** Sets the application clock used for timezone conversions.
     * @param configuredClock application clock
     */
    @Autowired(required = false)
    public void setClock(Clock configuredClock) {
        if (configuredClock != null) {
            this.clock = configuredClock;
        }
    }

    /** Sets the configured node override switches. The constructor already takes the maximum
     * number of collaborators the repository allows, so the configuration object joins through
     * the same required setter as the other capabilities.
     * @param overrides configured node override switches
     */
    @Autowired
    public void setNodeOverrides(NodeOverrideProperties overrides) {
        this.nodeAiOverride = overrides.isAiEnabled();
        this.nodeItemOverride = overrides.isItemsEnabled();
    }

    /** Sets whether node-level AI decisions override the pinned version.
     * @param enabled whether the node AI override applies
     */
    void setNodeAiOverride(boolean enabled) {
        this.nodeAiOverride = enabled;
    }

    /** Sets whether node-level item decisions override the pinned version.
     * @param enabled whether the node item override applies
     */
    void setNodeItemOverride(boolean enabled) {
        this.nodeItemOverride = enabled;
    }

    /** Checks opening preconditions that do not depend on the attempt type and returns
     * an existing active attempt if present. The retry budget and the allowed attempt types
     * are deliberately absent here: only the Roadmap gate can say which type the attempt
     * will have (issue #323), so those rules run against the effective type afterwards.
     * @param studentId student identity
     * @param challengeId challenge identity
     * @param courseId course identity
     * @return existing active attempt, if any
     */
    public Optional<AttemptEntity> findCurrent(UUID studentId, UUID challengeId, UUID courseId) {
        return transactions.execute(transactionStatus -> {
            ChallengeEntity challenge = findChallenge(challengeId);
            UUID organizationId = challenge.getOrganizationId();
            Optional<AttemptEntity> active = findActiveInTransaction(organizationId, studentId, challengeId, courseId);
            if (active.isPresent()) {
                return active;
            }
            ensureAvailable(challenge);
            ChallengeVersionEntity version = currentVersion(challenge);
            if (active.isEmpty()) {
                rejectPending(organizationId, studentId, challengeId, courseId, challenge.getType());
                openingRules.requireCooldown(organizationId, studentId, challengeId, courseId, settingsOf(version));
            }
            return active;
        });
    }

    /** Resolves the effective attempt type and applies the rules that depend on it,
     * once the Roadmap gate answered. The gate decides the type (issue #323), so the retry
     * budget and the allowed types are evaluated against the effective type on every opening
     * that reaches the gate, before any content or provisioning call. The insert transaction
     * applies the same rules again under its own lock, so no admission decision is skipped.
     * An LLM type the gate reports is the Roadmap lives policy of the node, not a request for
     * AI, so it skips the AI admission checks; the AI tutor is still decided at provisioning
     * by the challenge, node and cohort permissions. A requested LLM keeps those checks, so a
     * client cannot choose the variant to avoid staking a life.
     * @param studentId student identity
     * @param challengeId challenge identity
     * @param courseId course identity
     * @param gateType type reported by the gate, or null when unreported or unknown
     * @param requestedType type the request asked for
     * @param overrides gate-reported opening decisions (#302), never null
     * @param context pre-check inputs: cohort ceiling and exam flag, never null
     * @return category the opening must persist
     */
    public ChallengeCategory requireOpeningRules(UUID studentId, UUID challengeId, UUID courseId,
            AttemptType gateType, AttemptType requestedType, OpeningOverrides overrides,
            OpeningRuleContext context) {
        OpeningAdmission admission = transactions.execute(transactionStatus -> {
            ChallengeEntity challenge = findAvailableChallenge(challengeId);
            ChallengeVersionEntity version = currentVersion(challenge);
            ChallengeSettings settings = settingsOf(version);
            ChallengeCategory category = effectiveCategory(gateType, requestedType, settings);
            nextAttemptNumber(challenge.getOrganizationId(), studentId, courseId, category, version,
                    overrides.nodeParameters(), ceilingOf(context.captured()))
                    .requireWithinBudget(context.exam());
            return new OpeningAdmission(category, settings, challenge.getOrganizationId());
        });
        if (gateType != AttemptType.LLM) {
            openingRules.requireCategoryAllowed(
                    admission.category(), admission.settings(), courseId, admission.organizationId(),
                    overrides.aiAllowed());
        }
        return admission.category();
    }

    /** Resolves the category the opening persists.
     * The Roadmap gate is authoritative about the attempt type: the request only fills in
     * what a gate that reports none leaves open. The LLM variant is the one exception:
     * it belongs to the challenge, not to the node, so a requested LLM the version
     * allows survives a gate that reports NORMAL (a gate that reports LIVES still overrides
     * it, and a challenge that does not allow it never admits the variant at all).
     * @param gateType type reported by the gate, or null when unreported or unknown
     * @param requestedType type the request asked for
     * @param settings settings of the version the attempt would be pinned to
     * @return category to persist on the attempt
     */
    private static ChallengeCategory effectiveCategory(AttemptType gateType, AttemptType requestedType,
            ChallengeSettings settings) {
        boolean requestedLlmIsAdmitted = requestedType == AttemptType.LLM
                && settings.llmAllowed() && gateType != AttemptType.LIVES;
        if (requestedLlmIsAdmitted) {
            return ChallengeCategory.LLM;
        }
        return (gateType != null ? gateType : requestedType).toChallengeCategory();
    }

    /** Reads a course-local active attempt in its own transaction.
     * @param organizationId organization owning the records
     * @param studentId student identity
     * @param challengeId challenge identity
     * @param courseId course identity
     * @return active attempt, if any
     */
    public Optional<AttemptEntity> findActive(UUID organizationId, UUID studentId, UUID challengeId, UUID courseId) {
        return transactions.execute(transactionStatus ->
                findActiveInTransaction(organizationId, studentId, challengeId, courseId));
    }

    /** Saves the PROVISIONING row with the kind of attempt the opening persists and the
     * student's item choice frozen in the same insert (issue #407), so a reservation that
     * runs right after the commit already reads it. A resumed attempt is returned as it is.
     * An exam attempt keeps the numbered NORMAL series, so it is numbered exactly like a
     * normal attempt, but it never puts a life at stake.
     * @param target student, challenge, course and node of the opening
     * @param kind category of the attempt and whether it is an exam attempt
     * @param captured validated reward parameters and cohort retry ceiling of this opening
     * @param overrides gate-reported opening decisions, or null for none
     * @param itemsDeclined whether the student starts this new attempt without items
     * @return persisted attempt, or the active one when it already existed
     */
    public AttemptEntity saveProvisioning(AttemptTarget target, AttemptOpeningKind kind,
            RewardSnapshotCapture.CapturedParameters captured, OpeningOverrides overrides, boolean itemsDeclined) {
        if (target.nodeId() == null) {
            throw ValidationException.required("Roadmap node is required", "nodeId");
        }
        Objects.requireNonNull(captured, "captured");
        OpeningOverrides decisions = overrides == null ? OpeningOverrides.NONE : overrides;
        return transactions.execute(transactionStatus -> createProvisioning(
                target, kind, captured, decisions, itemsDeclined));
    }

    /** Rejects a challenge of another organization exactly like a missing one.
     * @param challengeId challenge identity
     * @param organizationId the student's organization
     */
    public void requireSameOrganization(UUID challengeId, UUID organizationId) {
        challenges.findById(challengeId)
                .filter(challenge -> !challenge.belongsTo(organizationId))
                .ifPresent(challenge -> {
                    throw new ChallengeNotFoundException(challengeId);
                });
    }

    /** Reads a challenge content type if the challenge still exists.
     * @param challengeId challenge identity
     * @return challenge content type, if present
     */
    public Optional<ChallengeType> existingChallengeType(UUID challengeId) {
        return challenges.findById(challengeId).map(ChallengeEntity::getType);
    }

    /** Resolves the content owner for an already-persisted attempt.
     * @param challengeId challenge identity
     * @return challenge content type
     */
    public ChallengeType challengeType(UUID challengeId) {
        return challenges.findById(challengeId)
                .orElseThrow(() -> new ChallengeNotFoundException(challengeId)).getType();
    }

    /** Freezes the effective AI tutor permission for practical workspace provisioning under lock.
     * Once set, subsequent retries and resends reuse the persisted value even if the course AI
     * setting changes.
     * @param attemptId attempt identity
     * @param effectiveTutor effective tutor permission resolved before the transaction
     * @return stored tutor permission
     */
    public boolean freezeTutor(UUID attemptId, boolean effectiveTutor) {
        return Boolean.TRUE.equals(transactions.execute(transactionStatus -> {
            AttemptEntity current = attempts.findByIdForUpdate(attemptId)
                    .orElseThrow(() -> new AttemptNotFoundException(attemptId));
            if (current.getTutorEnabled() == null) {
                current.setTutorEnabled(effectiveTutor);
                current.setUpdatedAt(LocalDateTime.now(clock));
                AttemptEntity saved = attempts.saveAndFlush(current);
                return saved != null && saved.getTutorEnabled() != null
                        ? saved.getTutorEnabled()
                        : current.getTutorEnabled();
            }
            return current.getTutorEnabled();
        }));
    }

    /** Records synchronous remote work before making any side effecting HTTP call.
     * @param attemptId stable provisioning identity
     */
    public void beginSynchronousProvisioning(UUID attemptId) {
        transactions.executeWithoutResult(transactionStatus -> {
            AttemptEntity current = attempts.findByIdForUpdate(attemptId)
                    .orElseThrow(() -> new AttemptNotFoundException(attemptId));
            if (current.getStatus() == AttemptStatus.STARTED) {
                return;
            }
            if (current.getStatus() != AttemptStatus.PROVISIONING) {
                throw new AttemptAlreadyClosedException(attemptId, current.getStatus());
            }
            if (current.getReservationRequestedAt() == null) {
                current.setReservationRequestedAt(LocalDateTime.now(clock));
                attempts.saveAndFlush(current);
            }
        });
    }

    /** Cancels a provisioning attempt after a definitive Accounting refusal that applied nothing.
     * The row lock, the settlement of an unknown reservation and the cancellation share one
     * transaction, so a deferred or refused cancellation never commits the checkpoint alone.
     * A recorded reservation or an activation is left untouched.
     * @param attemptId attempt identity
     * @param detail definitive refusal detail
     * @return whether this call closed the pending attempt
     */
    public boolean cancelRefusedProvisioning(UUID attemptId, String detail) {
        return Boolean.TRUE.equals(transactions.execute(transactionStatus -> {
            AttemptEntity current = attempts.findByIdForUpdate(attemptId).orElse(null);
            if (current == null) {
                return false;
            }
            boolean settled = false;
            if (current.getStatus() == AttemptStatus.PROVISIONING
                    && current.getReservationRequestedAt() != null
                    && current.getReservationConfirmedAt() == null) {
                current.setReservationConfirmedAt(LocalDateTime.now(clock));
                settled = true;
            }
            boolean closed = closures.closeProvisioningAsCancelled(attemptId, detail);
            if (!closed && settled) {
                // The cancellation deferred: do not commit a checkpoint for work it may still
                // treat as unknown.
                transactionStatus.setRollbackOnly();
            }
            return closed;
        }));
    }

    /** Effective AI assistance level of an attempt: the frozen one when it exists, otherwise the node level
     * when the node set one, otherwise the tutor type of the pinned challenge version, and none when the AI
     * permission is off. The node level only counts while the node AI override is enabled, like the rest of
     * the node AI decisions.
     * @param attempt attempt being provisioned
     * @param llmAllowed effective AI permission
     * @return the effective policy, not persisted
     */
    public AiPolicy effectiveAiPolicy(AttemptEntity attempt, boolean llmAllowed) {
        if (attempt.getAiPolicy() != null) {
            return attempt.getAiPolicy();
        }
        ChallengeSettings settings = settingsOf(versions.pinned(attempt));
        AiPolicy nodePolicy = nodeAiOverride ? attempt.getNodeAiPolicy() : null;
        return AiPolicyRules.effective(llmAllowed, nodePolicy, settings.tutorMode());
    }

    /** Freezes the effective AI assistance level for practical workspace provisioning under lock.
     * Once set, retries and resends reuse the stored value even if the node or the tutor mode changes.
     * @param attemptId attempt identity
     * @param llmAllowed effective AI permission already frozen for the attempt
     * @return stored policy
     */
    public AiPolicy freezeAiPolicy(UUID attemptId, boolean llmAllowed) {
        return transactions.execute(transactionStatus -> {
            AttemptEntity current = attempts.findByIdForUpdate(attemptId)
                    .orElseThrow(() -> new AttemptNotFoundException(attemptId));
            if (current.getAiPolicy() == null) {
                current.setAiPolicy(effectiveAiPolicy(current, llmAllowed));
                current.setUpdatedAt(LocalDateTime.now(clock));
                attempts.saveAndFlush(current);
            }
            return current.getAiPolicy();
        });
    }

    /** Persists a synchronous reservation under lock before calling provision.
     * This guarantees that a definitive rejection that cancels the provisioning attempt
     * will report the reserved items and the life hold in CHALLENGE_ABORTED.
     * @param attemptId attempt identity
     * @param reservedItems items reserved in Accounting/Inventory
     * @param lifeHoldId life hold in Accounting, or null
     * @return updated attempt
     */
    public AttemptEntity recordReservation(UUID attemptId, List<ReservedItem> reservedItems, String lifeHoldId) {
        return transactions.execute(transactionStatus -> {
            AttemptEntity current = attempts.findByIdForUpdate(attemptId)
                    .orElseThrow(() -> new AttemptNotFoundException(attemptId));
            if (current.getStatus() == AttemptStatus.STARTED) {
                return current;
            }
            if (current.getStatus() != AttemptStatus.PROVISIONING) {
                throw new AttemptAlreadyClosedException(attemptId, current.getStatus());
            }
            applyReservedItems(current, reservedItems);
            current.setLifeHoldId(lifeHoldId);
            current.setReservationConfirmedAt(LocalDateTime.now(clock));
            current.setUpdatedAt(LocalDateTime.now(clock));
            return attempts.saveAndFlush(current);
        });
    }

    /** Activates a verified attempt under its row lock.
     * @param attemptId attempt identity
     * @param type content type
     * @param reservedItems Accounting item instance IDs
     * @param lifeHoldId Accounting life-hold identifier, or null when no life was reserved
     * @return the locked started attempt
     */

    public AttemptEntity activate(UUID attemptId, ChallengeType type, List<ReservedItem> reservedItems, String lifeHoldId) {
        return activate(attemptId, type, reservedItems, lifeHoldId, null);
    }

    /** Activates asynchronous work only while its provisioning age is valid under lock.
     * @param attemptId attempt identity
     * @param maximumAge maximum provisioning duration
     * @return activated, already-closed, or overdue pending attempt
     */
    public AttemptEntity activateAsync(UUID attemptId, Duration maximumAge) {
        return activate(attemptId, ChallengeType.PRACTICAL, List.of(), null, maximumAge);
    }

    /** Computes the academic deadline of an activation that starts at {@code startedAt}.
     * A relative timer runs from the activation instant; the version due date still caps it.
     * @param attempt provisioning attempt
     * @param startedAt decided academic start
     * @return the effective deadline, or null when the attempt is unlimited
     */
    public LocalDateTime activationExpiresAt(AttemptEntity attempt, LocalDateTime startedAt) {
        ChallengeVersionEntity version = versions.pinned(attempt);
        if (version == null || startedAt == null) {
            return null;
        }
        Integer timeLimit = NodeParameterRules.timeLimitMinutes(version, attempt);
        LocalDateTime timerExpiration = timeLimit != null && timeLimit > 0
                ? startedAt.plusMinutes(timeLimit) : null;
        return AttemptExpirationPolicy.effectiveEnd(timerExpiration, attempt, version);
    }

    /** Commits the activation whose start/deadline were decided before the remote acknowledgement.
     * The persisted pair never moves: a replay returns the already started attempt.
     * @param attemptId attempt identity
     * @param activationKey activation identity Motor persisted before calling Tema 05
     * @return started attempt, or the unchanged attempt when it is no longer pending
     */
    public AttemptEntity confirmAsyncActivation(UUID attemptId, UUID activationKey) {
        return transactions.execute(transactionStatus -> {
            AttemptEntity current = attempts.findByIdForUpdate(attemptId)
                    .orElseThrow(() -> new AttemptNotFoundException(attemptId));
            if (current.getStatus() == AttemptStatus.STARTED) {
                return current;
            }
            if (current.getStatus() != AttemptStatus.PROVISIONING
                    || !Boolean.FALSE.equals(current.getCountsTowardBudget())) {
                return current;
            }
            if (current.getActivationKey() == null || !current.getActivationKey().equals(activationKey)) {
                throw new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_CONFLICT",
                        HttpStatus.CONFLICT, "The remote activation does not belong to this attempt");
            }
            if (current.getActivationStartedAt() == null
                    || current.getReservationConfirmedAt() == null
                    || current.getProvisioningRequestedAt() == null) {
                throw new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_STATE_CONFLICT",
                        HttpStatus.CONFLICT, "The practical activation checkpoints are incomplete");
            }
            ChallengeVersionEntity version = versions.pinned(current);
            if (version == null) {
                throw new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_STATE_CONFLICT",
                        HttpStatus.CONFLICT, "The practical activation has no pinned version");
            }
            current.setStartedAt(current.getActivationStartedAt());
            current.setExpiresAt(current.getActivationDeadline());
            return start(current, ChallengeType.PRACTICAL, version, true, LocalDateTime.now(clock));
        });
    }

    private AttemptEntity activate(UUID attemptId, ChallengeType type, List<ReservedItem> reservedItems,
            String lifeHoldId, Duration maximumAge) {
        return transactions.execute(transactionStatus -> {
            AttemptEntity current = attempts.findByIdForUpdate(attemptId)
                    .orElseThrow(() -> new AttemptNotFoundException(attemptId));
            LocalDateTime now = LocalDateTime.now(clock);
            if (current.getStatus() == AttemptStatus.STARTED) {
                return current;
            }
            if (!isWithinProvisioningAge(current, maximumAge, now)) {
                return current;
            }
            validateProvisioningStatus(current.getStatus(), type);
            boolean asynchronous = Boolean.FALSE.equals(current.getCountsTowardBudget());
            applyReservation(current, asynchronous, reservedItems, lifeHoldId);
            ChallengeVersionEntity version = versions.pinned(current);
            if (isBornExpired(current, version, type, now)) {
                // The cancellation joins this transaction and commits with the closure event.
                closures.closeProvisioningAsCancelled(current.getId(), ACTIVATION_DEADLINE_PASSED);
                return current;
            }
            return start(current, type, version, asynchronous, now);
        });
    }

    /** Checks the optional provisioning age bound of the asynchronous opening.
     * @param current attempt under lock
     * @param maximumAge maximum provisioning age, or null for a synchronous opening
     * @param now current time
     * @return whether the activation may continue
     */
    private static boolean isWithinProvisioningAge(
            AttemptEntity current, Duration maximumAge, LocalDateTime now) {
        return maximumAge == null || (current.getStatus() == AttemptStatus.PROVISIONING
                && Boolean.FALSE.equals(current.getCountsTowardBudget())
                && current.getCreatedAt().plus(maximumAge).isAfter(now));
    }

    /** Persists the reservation before the activation decision.
     * An asynchronous attempt already persisted it; a synchronous one carries it as parameters.
     * @param current attempt under lock
     * @param asynchronous whether the opening was persisted for asynchronous provisioning
     * @param reservedItems reserved items, when the caller reserved them
     * @param lifeHoldId life hold, when the caller reserved one
     */
    private static void applyReservation(AttemptEntity current, boolean asynchronous,
            List<ReservedItem> reservedItems, String lifeHoldId) {
        if (asynchronous) {
            if (current.getReservationConfirmedAt() == null || current.getProvisioningRequestedAt() == null) {
                throw new PracticalAttemptProvisioningException("PRACTICAL_ATTEMPT_STATE_CONFLICT",
                        HttpStatus.CONFLICT, "The practical attempt has not finished provisioning");
            }
            return;
        }
        // Persisted before the activation decision so a cancellation still reports the
        // reserved items and the life hold to Accounting.
        applyReservedItems(current, reservedItems);
        current.setLifeHoldId(lifeHoldId);
    }

    /** Tells whether the attempt would start past its effective deadline.
     * A MARK_LATE version keeps the documented late-acceptance flow.
     * @param current attempt under lock
     * @param version pinned version, or null in hand-built tests
     * @param type content type that supplies the timeout default
     * @param now current time
     * @return whether the attempt must be cancelled instead of started
     */
    private static boolean isBornExpired(AttemptEntity current, ChallengeVersionEntity version,
            ChallengeType type, LocalDateTime now) {
        LocalDateTime end = effectiveEnd(current, version);
        TimeLimitAction onTimeLimit = AttemptExpirationPolicy.effectiveAction(version, type);
        return end != null && !end.isAfter(now) && onTimeLimit != TimeLimitAction.MARK_LATE;
    }

    /** Marks the attempt as started and programs its timeout alarm.
     * @param current attempt under lock
     * @param type content type
     * @param version pinned version
     * @param asynchronous whether the asynchronous marker must be consumed
     * @param now start instant
     * @return persisted started attempt
     */
    private AttemptEntity start(AttemptEntity current, ChallengeType type,
            ChallengeVersionEntity version, boolean asynchronous, LocalDateTime now) {
        if (asynchronous) {
            current.setCountsTowardBudget(Boolean.TRUE);
        }
        current.setStatus(AttemptStatus.STARTED);
        // An activation commit carries the start decided before its remote acknowledgement.
        current.setStartedAt(current.getStartedAt() == null ? now : current.getStartedAt());
        current.setUpdatedAt(now);
        expiration.scheduleExpiration(current, type, version);
        AttemptEntity saved = attempts.saveAndFlush(current);
        statusEvents.recordStatusChange(current, type);
        return saved;
    }

    /** Earliest end the attempt must respect: its frozen timer or the pinned version deadline.
     * @param attempt provisioning attempt under lock
     * @param version pinned version, or null in hand-built tests
     * @return effective end, or null when the attempt is unlimited
     */
    private static LocalDateTime effectiveEnd(AttemptEntity attempt, ChallengeVersionEntity version) {
        return AttemptExpirationPolicy.effectiveEnd(attempt.getExpiresAt(), attempt, version);
    }

    /** Records the latest practical workspace provisioning failure under the attempt row lock.
     * A late failure never overwrites an attempt that was already activated.
     * @param attemptId attempt identity
     * @param code stable machine-readable provisioning error code
     * @param httpStatus HTTP status of the validated 4xx problem behind the code, or null
     */
    public void recordPracticalWorkspaceFailure(UUID attemptId, String code, Integer httpStatus) {
        transactions.executeWithoutResult(transactionStatus -> attempts.findByIdForUpdate(attemptId)
                .filter(attempt -> attempt.getStatus() == AttemptStatus.PROVISIONING)
                .ifPresent(attempt -> applyWorkspaceFailure(attempt, code, httpStatus)));
    }

    private void applyWorkspaceFailure(AttemptEntity attempt, String code, Integer httpStatus) {
        LocalDateTime now = LocalDateTime.now(clock);
        attempt.setWorkspacePreparationError(code);
        attempt.setWorkspacePreparationHttpStatus(httpStatus);
        attempt.setWorkspacePreparationFailedAt(now);
        attempt.setUpdatedAt(now);
        attempts.saveAndFlush(attempt);
    }

    private void validateProvisioningStatus(AttemptStatus status, ChallengeType type) {
        if (status != AttemptStatus.PROVISIONING) {
            if (type == ChallengeType.THEORETICAL) {
                throw new TheoreticalAttemptProvisioningException("THEORETICAL_ATTEMPT_STATE_CONFLICT",
                        HttpStatus.CONFLICT, "The attempt can no longer be activated");
            }
            throw new PracticalAttemptProvisioningException("PRACTICAL_ATTEMPT_STATE_CONFLICT",
                    HttpStatus.CONFLICT, "The attempt can no longer be activated");
        }
    }

    static void applyReservedItems(AttemptEntity current, List<ReservedItem> reservedItems) {
        if (reservedItems == null || current.getReservedItemSnapshot() != null) {
            return;
        }
        String usedItems = reservedItems.stream()
                .map(ReservedItem::itemInstanceId)
                .filter(Objects::nonNull)
                .distinct()
                .map(UUID::toString)
                .collect(Collectors.joining(","));
        current.setUsedItems(usedItems.isBlank() ? null : usedItems);
        String effects = reservedItems.stream()
                .map(ReservedItem::effect)
                .filter(e -> e != null && !e.isBlank())
                .collect(Collectors.joining(","));
        current.setItemEffects(effects.isBlank() ? null : effects);
        current.setReservedItemSnapshot(reservedItems.stream()
                .map(item -> new ReservedItemSnapshot(item.itemInstanceId(), item.effect(), item.multiplier()))
                .toList());
    }

    /** Computes whether a life is at stake for the given attempt.
     * The retry budget is the set of attempts that do not risk a life: with N retries the first
     * N attempts are free and the attempt N+1, plus every later one, puts a life at stake
     * (issue #449). The series allowance was frozen by its first NORMAL attempt, so a later
     * academic version or a Courses edit cannot change it. LLM attempts never consume lives, so
     * they never put one at stake. For RECOVERY attempts, always false. An exam attempt is
     * numbered like a NORMAL one but never puts a life at stake, so the exam is never decided by
     * the life balance. A repeat of a challenge the student already approved earns nothing, so it
     * stakes nothing either: a replay that cannot win a reward must not cost a life.
     * @param attempt provisioning attempt
     * @return true when a life will be settled on closure
     */
    public boolean lifeAtStake(AttemptEntity attempt) {
        return canStakeALife(attempt) && attempt.getAttemptNumber() >= 1 + attempt.requireEffectiveRetries()
                && !alreadyApproved(attempt);
    }

    /** Predicts, without writing anything, the stake of the next NORMAL attempt of a student.
     * Applies the same numbering, series allowance and approval rule {@link #lifeAtStake} applies
     * when that attempt opens. An active attempt is resumed instead of opening a new one: resuming
     * stakes no new life, so it answers false with the attempt's frozen number and allowance. A
     * life the attempt still has to reserve is refused by Accounting at the reservation. A legacy
     * series without a frozen allowance has no reliable answer. Runs in the caller's transaction.
     * @param organizationId the caller's organization; the challenge must belong to it
     * @param studentId student identity
     * @param courseId course identity
     * @param challengeId challenge identity
     * @param node node parameters the gate would report, never null
     * @param ceiling cohort PAR-13 retry ceiling
     * @return the predicted stake, or empty when the challenge cannot be opened by this organization
     *     or its series has no frozen allowance
     */
    public Optional<NextAttemptStake> nextNormalAttemptStake(UUID organizationId, UUID studentId, UUID courseId,
            UUID challengeId, NodeCustomParameters node, int ceiling) {
        Optional<ChallengeEntity> challenge = challenges.findById(challengeId)
                .filter(found -> found.belongsTo(organizationId))
                .filter(found -> found.getStatus() == ChallengeStatus.PUBLISHED && found.getArchivedAt() == null)
                .filter(found -> found.getCurrentVersion() != null);
        if (challenge.isEmpty()) {
            return Optional.empty();
        }
        ChallengeVersionEntity version;
        try {
            version = versions.current(challenge.get());
        } catch (ChallengeVersionNotFoundException missing) {
            return Optional.empty();
        }
        Optional<AttemptEntity> active = findActiveInTransaction(organizationId, studentId, challengeId, courseId);
        if (active.isPresent()) {
            AttemptEntity current = active.get();
            return Optional.of(new NextAttemptStake(false, current.getAttemptNumber(),
                    current.getEffectiveRetries()));
        }
        AttemptPlan plan;
        try {
            plan = nextAttemptNumber(organizationId, studentId, courseId, ChallengeCategory.NORMAL,
                    version, node, ceiling);
        } catch (IllegalStateException legacySeries) {
            // The opening fails the same way; only this challenge loses its answer.
            LOGGER.warn("NEXT_ATTEMPT_STAKE_UNKNOWN challengeId={} reason={}", challengeId,
                    legacySeries.getMessage());
            return Optional.empty();
        }
        // The IDE tutorial opens without rewards and without a life at stake (see canStakeALife): the prediction says the same.
        boolean stake = !challenge.get().isIdeTutorial() && plan.attemptNumber() >= 1 + plan.effectiveRetries()
                && !attempts.existsCompletedRewardApproval(organizationId, studentId, challengeId, courseId, NO_ATTEMPT);
        return Optional.of(new NextAttemptStake(stake, plan.attemptNumber(), plan.effectiveRetries()));
    }

    /** Predicted stake of the next NORMAL attempt.
     * @param lifeAtStake whether opening it would put a new life at stake; false when an active
     *     attempt is resumed instead
     * @param attemptNumber number in the NORMAL series, null for an active RECOVERY or LLM attempt
     * @param effectiveRetries series allowance, null for an active legacy attempt
     */
    public record NextAttemptStake(boolean lifeAtStake, Integer attemptNumber, Integer effectiveRetries) {
    }

    // Reuses the entitlement boundary of the reward policy: only a definitive approval of the
    // same challenge in the same cohort removes both the prize and the risk.
    private boolean alreadyApproved(AttemptEntity attempt) {
        return attempts.existsCompletedRewardApproval(attempt.getOrganizationId(), attempt.getStudentId(),
                attempt.getChallengeId(), attempt.getCourseId(), attempt.getId());
    }

    private static boolean canStakeALife(AttemptEntity attempt) {
        // Un intento sin recompensas (el tutorial del IDE) no apuesta una vida: no puede ganar nada.
        if (attempt.isExam() || attempt.isRewardsSuppressed()) {
            return false;
        }
        ChallengeCategory category = attempt.getCategory() == null ? ChallengeCategory.NORMAL : attempt.getCategory();
        if (category == ChallengeCategory.RECOVERY || category == ChallengeCategory.LLM) {
            return false;
        }
        return attempt.getAttemptNumber() != null && attempt.getChallengeVersionId() != null;
    }

    /** Reads item selection rules for a provisioning attempt, applying the node
     * overrides the opening froze when the gate reported them (#302).
     * @param attempt provisioning attempt
     * @return item selection rules for its pinned version
     */
    public ItemReservationPolicy itemReservationPolicy(AttemptEntity attempt) {
        return itemPolicy(attempt, versions.pinned(attempt));
    }

    private ItemReservationPolicy itemPolicy(AttemptEntity attempt, ChallengeVersionEntity version) {
        return NodeItemPolicyRules.itemPolicy(VersionItemPolicy.of(version), attempt, nodeItemOverride);
    }

    /** Resolves, from a single read of the pinned version and the course AI capability,
     * the deadline, the life at stake, the item rules, the AI permission and the AI roles
     * that provisioning a NORMAL or LLM attempt needs.
     * The node AI decision, when it froze one, wins over the challenge; the cohort keeps its
     * veto. The IDE tutorial always provisions without AI.
     * @param attempt provisioning attempt
     * @return provisioning terms of its pinned version
     */
    public ProvisioningTerms provisioningTerms(AttemptEntity attempt) {
        ChallengeVersionEntity version = versions.pinned(attempt);
        ChallengeSettings settings = settingsOf(version);
        Optional<ChallengeEntity> challenge = attemptChallenge(attempt);
        boolean ideTutorial = challenge.map(ChallengeEntity::isIdeTutorial).orElse(false);
        boolean courseAi = !ideTutorial && courseAiClient != null && courseAiClient.isAiEnabled(
                attempt.getCourseId(), attempt.getOrganizationId());
        boolean aiTutorAllowed = nodeAiOverride
                ? NodeAiRules.aiTutorAllowed(settings, attempt, courseAi)
                : courseAi && Boolean.TRUE.equals(settings.llmAllowed());
        return new ProvisioningTerms(
                deadline(attempt, version),
                lifeAtStake(attempt),
                itemPolicy(attempt, version),
                AttemptExpirationPolicy.effectiveAction(version, challenge.map(ChallengeEntity::getType).orElse(null)),
                attempt.isExam(),
                aiTutorAllowed,
                settings.gradingMode(),
                ideTutorial ? List.of() : nodeAiRoles(attempt, aiTutorAllowed));
    }

    private List<String> nodeAiRoles(AttemptEntity attempt, boolean aiTutorAllowed) {
        return nodeAiOverride ? NodeAiRules.aiCorrectorRoles(attempt, aiTutorAllowed) : null;
    }

    /** Resolves the effective time-limit action of the pinned version, with defaults applied.
     * @param attempt attempt being provisioned
     * @return the action Tema 04 must apply when the attempt reaches its limit
     */
    public TimeLimitAction timeLimitAction(AttemptEntity attempt) {
        ChallengeVersionEntity version = versions.pinned(attempt);
        ChallengeType type = attemptChallenge(attempt).map(ChallengeEntity::getType).orElse(null);
        return AttemptExpirationPolicy.effectiveAction(version, type);
    }

    private Optional<ChallengeEntity> attemptChallenge(AttemptEntity attempt) {
        return attempt.getChallengeId() == null ? Optional.empty() : challenges.findById(attempt.getChallengeId());
    }

    /** Resolves the effective deadline for a provisioning attempt.
     * @param attempt attempt being provisioned
     * @return effective deadline instant, or null if unlimited
     */
    public Instant deadline(AttemptEntity attempt) {
        return deadline(attempt, versions.pinned(attempt));
    }

    private Instant deadline(AttemptEntity attempt, ChallengeVersionEntity version) {
        LocalDateTime timerExpiration = attempt.getExpiresAt();
        boolean asynchronousPending = attempt.getStartedAt() == null
                && Boolean.FALSE.equals(attempt.getCountsTowardBudget());
        if (timerExpiration == null && !asynchronousPending) {
            // A relative timer runs from the academic start. An unstarted asynchronous attempt
            // has no academic timer yet; its technical wait is bounded by the due date or the
            // workspace lifetime, never by a timer counted from the creation instant.
            Integer timeLimit = NodeParameterRules.timeLimitMinutes(version, attempt);
            if (timeLimit != null && timeLimit > 0) {
                LocalDateTime reference = attempt.getStartedAt() == null
                        ? attempt.getCreatedAt() : attempt.getStartedAt();
                if (reference == null) {
                    reference = LocalDateTime.now(clock);
                }
                timerExpiration = reference.plusMinutes(timeLimit);
            }
        }
        LocalDateTime effectiveEnd = AttemptExpirationPolicy.effectiveEnd(timerExpiration, attempt, version);
        return effectiveEnd == null ? null : effectiveEnd.atZone(clock.getZone()).toInstant();
    }

    @SuppressWarnings("PMD.NullAssignment")
    private AttemptEntity createProvisioning(AttemptTarget target, AttemptOpeningKind kind,
            RewardSnapshotCapture.CapturedParameters captured, OpeningOverrides overrides, boolean itemsDeclined) {
        UUID studentId = target.studentId();
        UUID challengeId = target.challengeId();
        UUID courseId = target.courseId();
        UUID nodeId = target.nodeId();
        ChallengeCategory category = kind.category();
        NodeCustomParameters parameters = overrides.nodeParameters();
        ChallengeEntity challenge = findAvailableChallenge(challengeId);
        ChallengeVersionEntity version = currentVersion(challenge);
        UUID organizationId = challenge.getOrganizationId();
        Optional<AttemptEntity> active = findActiveInTransaction(organizationId, studentId, challengeId, courseId);
        if (active.isPresent()) {
            return active.get();
        }
        rejectPending(organizationId, studentId, challengeId, courseId, challenge.getType());
        AttemptPlan plan = nextAttemptNumber(organizationId, studentId, courseId, category, version,
                parameters, ceilingOf(captured));
        plan.requireWithinBudget(kind.isExam());
        requireOpeningRulesOnInsert(organizationId, target, kind, settingsOf(version), overrides.aiAllowed());
        AttemptAvailabilityWindow window = overrides.availabilityWindow();
        if (!window.isOpenAt(clock.instant())) {
            throw new AttemptOutsideWindowException();
        }
        requireContentReady(challengeId, challenge.getType());
        requirePublicationUsable(challenge);
        Optional<ChallengePublicationRevisionEntity> freeze = publicationRevision.usableFreeze(challenge);

        // Content confirmation can take time. Evaluate the window and start the timer
        // only after it completes, so a slow confirmation cannot open past `until`.
        LocalDateTime now = LocalDateTime.now(clock);
        if (!window.isOpenAt(now.atZone(clock.getZone()).toInstant())) {
            throw new AttemptOutsideWindowException();
        }

        Integer timeLimit = NodeParameterRules.timeLimitMinutes(version, parameters);
        boolean hasTimeLimit = timeLimit != null && timeLimit > 0;
        LocalDateTime studentCloses = studentCloses(overrides);
        LocalDateTime finalClose = AttemptExpirationPolicy.finalClose(studentCloses, version.getDueDate());
        LocalDateTime expiresAt = null;
        if (challenge.getType() == ChallengeType.THEORETICAL) {
            LocalDateTime timerExpiration = hasTimeLimit ? now.plusMinutes(timeLimit) : null;
            expiresAt = AttemptExpirationPolicy.effectiveEnd(timerExpiration, finalClose);
        } else if (hasTimeLimit) {
            expiresAt = now.plusMinutes(timeLimit);
        }
        boolean asynchronous = openingRules.useAsyncProvisioning(challenge.getType(), timeLimit);
        if (asynchronous) {
            // The pending response carries no academic start or deadline; activation decides them.
            expiresAt = null;
        }
        // Exams, recoveries and LLM attempts never pay the retry penalty (D7).
        boolean penalized = category == ChallengeCategory.NORMAL && !kind.isExam();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .organizationId(challenge.getOrganizationId())
                .studentId(studentId)
                .challengeId(challengeId)
                .challengeVersionId(version.getId())
                .courseId(courseId)
                .nodeId(nodeId)
                .category(category)
                .attemptNumber(plan.attemptNumber())
                .effectiveRetries(plan.effectiveRetries())
                .isLate(Boolean.FALSE)
                .isExam(kind.isExam())
                .isMandatory(overrides.isMandatory() != null ? overrides.isMandatory() : version.getMandatory())
                .nodeTimeLimitMinutes(frozenTimeLimit(parameters))
                .nodeAllowedRetries(frozenRetries(parameters))
                .nodeAllowedItemTypes(frozenItemTypes(parameters))
                .nodeExamMode(parameters.examMode())
                .nodeIsExam(overrides.isExam())
                .courseSectionId(overrides.courseSectionId())
                .nodeUsesAi(parameters.usesAi())
                .nodeAiPolicy(overrides.nodeAiPolicy())
                .nodeAiRoles(frozenAiRoles(parameters))
                .nodeItemsAllowed(parameters.itemsAllowed())
                .nodeDifficulty(frozenDifficulty(parameters, captured))
                .rewardParametersSnapshot(captured.serialized())
                // El tutorial del IDE nace sin recompensas: el resto del sistema ya respeta este indicador.
                .rewardsSuppressed(challenge.isIdeTutorial())
                .publicationFreezeId(freeze.map(ChallengePublicationRevisionEntity::getId).orElse(null))
                .publicationId(freeze.map(ChallengePublicationRevisionEntity::getPublicationId).orElse(null))
                .publicationRevision(freeze.map(ChallengePublicationRevisionEntity::getPracticalRevision).orElse(null))
                .status(AttemptStatus.PROVISIONING)
                .countsTowardBudget(asynchronous ? Boolean.FALSE : null)
                .expiresAt(expiresAt)
                .effectiveClosesAt(studentCloses)
                .startedAt(null)
                .createdBy(studentId)
                .createdAt(now)
                .itemsDeclined(itemsDeclined)
                .depletionId(category == ChallengeCategory.RECOVERY
                        ? latestDepletion(organizationId, studentId, courseId) : null)
                .xpPenaltySourcesFrozen(penalized ? Boolean.TRUE : null)
                .build();
        return saveNew(attempt, penalized);
    }

    private AttemptEntity saveNew(AttemptEntity attempt, boolean penalized) {
        AttemptEntity saved;
        try {
            saved = attempts.saveAndFlush(attempt);
        } catch (DataIntegrityViolationException conflict) {
            throw new ActiveAttemptExistsException(conflict);
        }
        if (penalized) {
            penaltySources.freeze(saved);
        }
        return saved;
    }

    // Roadmap offers a recovery only at zero lives, so the latest debit to zero still in force is
    // the loss this recovery resolves. Fixed now, so a later closure cannot move the link.
    private UUID latestDepletion(UUID organizationId, UUID studentId, UUID courseId) {
        return lifeDepletions
                .findFirstByOrganizationIdAndStudentIdAndCourseIdAndReversedFalseOrderByDebitedAtDescReceivedAtDesc(
                        organizationId, studentId, courseId)
                .map(AttemptLifeDepletionEntity::getEventId)
                .orElse(null);
    }

    // The node overrides are frozen only when usable: an unusable number means the
    // pinned version stays in charge, exactly like an absent value.
    private static Integer frozenTimeLimit(NodeCustomParameters node) {
        return node.timeLimitMinutes() != null && node.timeLimitMinutes() > 0 ? node.timeLimitMinutes() : null;
    }

    private static Integer frozenRetries(NodeCustomParameters node) {
        return node.allowedRetries() != null && node.allowedRetries() >= 0 ? node.allowedRetries() : null;
    }

    // An explicitly reported list is always frozen, even when empty: empty means
    // "no item may be reserved", the exact opposite of the version's empty list.
    private static String frozenItemTypes(NodeCustomParameters node) {
        return node.restrictsItemTypes() ? String.join(",", node.allowedItemTypes()) : null;
    }

    // An explicitly reported role list is frozen even when empty: empty means
    // "the node grants no AI role", while null leaves the challenge evaluator in charge.
    private static String frozenAiRoles(NodeCustomParameters node) {
        return node.restrictsAiRoles() ? String.join(",", node.aiRoles()) : null;
    }

    // A reported difficulty is frozen only when it exists in the effective PAR-01 catalog;
    // unknown or missing keys leave the pinned version in charge (#403).
    private static String frozenDifficulty(
            NodeCustomParameters node,
            RewardSnapshotCapture.CapturedParameters captured) {
        if (node == null || node.difficulty() == null
                || node.difficulty().isBlank()
                || node.difficulty().length() > MAX_NODE_DIFFICULTY_LENGTH) {
            return null;
        }
        if (captured != null && captured.snapshot() != null) {
            return captured.snapshot().hasDifficulty(node.difficulty()) ? node.difficulty() : null;
        }
        // Compatibility for callers that only carry the persisted wire snapshot.
        if (captured != null && captured.serialized() != null
                && captured.serialized().contains("\"" + node.difficulty() + "\"")) {
            return node.difficulty();
        }
        return null;
    }

    private void rejectPending(UUID organizationId, UUID studentId, UUID challengeId, UUID courseId,
            ChallengeType type) {
        if (attempts.existsPendingAttemptForChallengeType(organizationId, studentId, challengeId, courseId, type,
                List.of(AttemptStatus.SUBMITTED, AttemptStatus.EVALUATING, AttemptStatus.PENDING_MANUAL))) {
            throw new ActiveAttemptExistsException();
        }
    }

    /** Closing instant of the student's exception (teacher reopening), frozen on the new attempt.
     * Null without an exception, so the version due date keeps capping the attempt as before.
     * @param overrides gate decisions of this opening
     * @return closing instant in the application zone, or null
     */
    private LocalDateTime studentCloses(OpeningOverrides overrides) {
        Instant until = overrides.studentExceptionUntil();
        return until == null ? null : LocalDateTime.ofInstant(until, clock.getZone());
    }

    private static Integer ceilingOf(RewardSnapshotCapture.CapturedParameters captured) {
        return captured == null ? null : captured.maxRetries();
    }

    private AttemptPlan nextAttemptNumber(
            UUID organizationId,
            UUID studentId,
            UUID courseId,
            ChallengeCategory category,
            ChallengeVersionEntity version,
            NodeCustomParameters node,
            Integer ceiling) {
        UUID challengeId = version.getChallengeId();
        if (category == ChallengeCategory.NORMAL) {
            long previous = attempts.countBudgetAttempts(
                    organizationId, studentId, challengeId, courseId, ChallengeCategory.NORMAL);
            int number = Math.toIntExact(previous + 1);
            // The node override is per course and must win over the Motor's general configuration:
            // every new opening reads it again, so a professor lowering it applies to the next
            // attempt. Without an override the series keeps the allowance frozen at its first attempt.
            Integer effectiveRetries = null;
            if (previous > 0) {
                effectiveRetries = previousSeriesAllowance(organizationId, studentId, challengeId,
                        courseId, version, node, ceiling);
            } else if (ceiling != null) {
                effectiveRetries = firstSeriesAllowance(version, node, ceiling);
            }
            return new AttemptPlan(number, effectiveRetries);
        }
        // Recovery and LLM attempts do not consume the numbered series and never establish its
        // allowance: they carry the frozen value when the series already started, or the
        // prospective value of the version, the node and the cohort ceiling otherwise.
        if (ceiling == null) {
            return new AttemptPlan(null, null);
        }
        return new AttemptPlan(null, nonNormalSeriesAllowance(
                organizationId, studentId, challengeId, courseId, version, node, ceiling));
    }

    /**
     * Resolves the allowance for an attempt that follows the first one of the NORMAL series.
     * An explicit node budget is recomputed against the current cohort ceiling; otherwise the
     * series keeps the value frozen by its first attempt.
     *
     * @param organizationId organization owning the records
     * @param studentId student identity
     * @param challengeId challenge identity
     * @param courseId course identity
     * @param version academic version the new attempt is pinned to
     * @param node gate-reported node parameters, or null
     * @param ceiling cohort PAR-13 retry ceiling, or null
     * @return additional attempts allowed for this opening
     */
    private Integer previousSeriesAllowance(UUID organizationId, UUID studentId, UUID challengeId,
            UUID courseId, ChallengeVersionEntity version, NodeCustomParameters node, Integer ceiling) {
        if (node == null || node.allowedRetries() == null) {
            return frozenSeriesAllowance(organizationId, studentId, challengeId, courseId);
        }
        int cap = ceiling != null
                ? ceiling
                : frozenSeriesAllowance(organizationId, studentId, challengeId, courseId);
        return Math.min(NodeParameterRules.retries(version, node), cap);
    }

    /**
     * Reads the allowance frozen by the first NORMAL attempt of the series.
     * The row always exists when a previous NORMAL attempt was counted; a legacy row without the
     * frozen value fails explicitly instead of silently using the version allowance.
     *
     * @param organizationId organization owning the records
     * @param studentId student identity
     * @param challengeId challenge identity
     * @param courseId course identity
     * @return frozen additional attempts allowed by the series
     */
    private int frozenSeriesAllowance(UUID organizationId, UUID studentId, UUID challengeId, UUID courseId) {
        return attempts
                .findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndCategoryOrderByAttemptNumberAsc(
                        organizationId, studentId, challengeId, courseId, ChallengeCategory.NORMAL)
                .orElseThrow(() -> new IllegalStateException(
                        "NORMAL series has attempts but no first attempt for student=" + studentId
                                + " challenge=" + challengeId + " cohort=" + courseId))
                .requireEffectiveRetries();
    }

    private int nonNormalSeriesAllowance(
            UUID organizationId,
            UUID studentId,
            UUID challengeId,
            UUID courseId,
            ChallengeVersionEntity version,
            NodeCustomParameters node,
            int ceiling) {
        return attempts
                .findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndCategoryOrderByAttemptNumberAsc(
                        organizationId, studentId, challengeId, courseId, ChallengeCategory.NORMAL)
                .map(AttemptEntity::requireEffectiveRetries)
                .orElseGet(() -> firstSeriesAllowance(version, node, ceiling));
    }

    /**
     * Freezes the allowance of a series from the retry budget in force (the node override, when
     * reported, otherwise the pinned version) and the cohort retry ceiling captured for this
     * opening. The captured ceiling is mandatory; no legacy or global default applies.
     *
     * @param version academic version the new attempt is pinned to
     * @param node node-level overrides of this opening, never null
     * @param ceiling cohort PAR-13 retry ceiling
     * @return frozen additional attempts allowed by the series
     */
    private int firstSeriesAllowance(
            ChallengeVersionEntity version,
            NodeCustomParameters node,
            int ceiling) {
        return Math.min(NodeParameterRules.retries(version, node), ceiling);
    }

    /**
     * Number and frozen allowance the new attempt must persist.
     *
     * @param attemptNumber numbered position in the NORMAL series, null for RECOVERY and LLM
     * @param effectiveRetries frozen additional attempts allowed by the series
     */
    private record AttemptPlan(Integer attemptNumber, Integer effectiveRetries) {

        /**
         * Refuses an exam attempt past the retry budget. The budget is the set of attempts
         * that do not risk a life: a NORMAL attempt past it is admitted because it pays with a
         * life (issue #449), but an exam never stakes one and cannot pay, so it keeps the hard
         * limit.
         *
         * @param isExam whether the gate decided an exam attempt
         */
        void requireWithinBudget(boolean isExam) {
            if (isExam && attemptNumber != null && effectiveRetries != null
                    && attemptNumber > 1 + effectiveRetries) {
                throw new AttemptsExhaustedException();
            }
        }
    }

    /** Re-applies the opening rules inside the insert transaction. An LLM type the gate
     * reported is the node lives policy, so only the cooldown applies to it.
     * @param organizationId organization owning the records
     * @param target student, challenge and course of the opening
     * @param kind category of the attempt and whether the gate reported LLM
     * @param settings settings of the version the attempt is pinned to
     * @param nodeAiAllowed gate-reported node AI policy, or null when unreported
     */
    private void requireOpeningRulesOnInsert(UUID organizationId, AttemptTarget target, AttemptOpeningKind kind,
            ChallengeSettings settings, Boolean nodeAiAllowed) {
        if (kind.llmFromGate()) {
            openingRules.requireCooldown(organizationId, target.studentId(), target.challengeId(),
                    target.courseId(), settings);
        } else {
            openingRules.requireAllowed(organizationId, target.studentId(), target.challengeId(),
                    target.courseId(), kind.category(), settings, nodeAiAllowed);
        }
    }

    /** Challenge rules resolved before checking cohort policy remotely.
     * @param category effective category to persist
     * @param settings challenge settings from the resolved version
     * @param organizationId organization of the challenge, which owns the opened attempt
     */
    private record OpeningAdmission(ChallengeCategory category, ChallengeSettings settings, UUID organizationId) {
    }

    private static ChallengeSettings settingsOf(ChallengeVersionEntity version) {
        return AcademicVersions.definition(version).settings();
    }

    private Optional<AttemptEntity> findActiveInTransaction(
            UUID organizationId, UUID studentId, UUID challengeId, UUID courseId) {
        Optional<AttemptEntity> started = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                organizationId, studentId, challengeId, courseId, AttemptStatus.STARTED);
        return started.isPresent()
                ? started
                : attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                        organizationId, studentId, challengeId, courseId, AttemptStatus.PROVISIONING);
    }

    private void requirePublicationUsable(ChallengeEntity challenge) {
        if (!publicationRevision.isPublicationUsable(challenge)) {
            throw new PracticalAttemptProvisioningException("PRACTICAL_CONTENT_NOT_READY", HttpStatus.CONFLICT,
                    "The practical publication has not been frozen with Tema 05");
        }
    }

    private void requireContentReady(UUID challengeId, ChallengeType type) {
        if (content.isConfirmed(challengeId)) {
            return;
        }
        if (type == ChallengeType.THEORETICAL) {
            LOGGER.warn("THEORETICAL_CONTENT_NOT_READY phase=content-precheck challengeId={}", challengeId);
            throw new TheoreticalAttemptProvisioningException("THEORETICAL_CONTENT_NOT_READY", HttpStatus.CONFLICT,
                    "The theoretical content has not been confirmed by Tema 04");
        }
        throw new PracticalAttemptProvisioningException("PRACTICAL_CONTENT_NOT_READY", HttpStatus.CONFLICT,
                "The practical content has not been confirmed by Tema 05");
    }

    private ChallengeEntity findAvailableChallenge(UUID challengeId) {
        ChallengeEntity challenge = findChallenge(challengeId);
        ensureAvailable(challenge);
        return challenge;
    }

    private ChallengeEntity findChallenge(UUID challengeId) {
        return challenges.findById(challengeId)
                .orElseThrow(() -> new ChallengeNotFoundException(challengeId));
    }

    private static void ensureAvailable(ChallengeEntity challenge) {
        if (challenge.getStatus() != ChallengeStatus.PUBLISHED || challenge.getArchivedAt() != null) {
            throw new ChallengeUnavailableException(challenge.getId(), challenge.getStatus(), challenge.getArchivedAt());
        }
    }

    private ChallengeVersionEntity currentVersion(ChallengeEntity challenge) {
        if (challenge.getCurrentVersion() == null) {
            throw new ChallengeVersionUnavailableException();
        }
        try {
            return versions.current(challenge);
        } catch (ChallengeVersionNotFoundException missing) {
            throw new ChallengeVersionUnavailableException(missing);
        }
    }

    /** What provisioning needs from the version an attempt is pinned to.
     * @param deadline effective deadline, or null when unlimited
     * @param lifeAtStake whether a life is settled on closure
     * @param itemPolicy item selection rules of the version, with the node overrides applied
     * @param onTimeLimit effective time-limit action of the pinned version, or null when unlimited
     * @param isExam whether the attempt is an exam: true only when the gate reported it, false
     *     for every other attempt. It is the decided flag, never the raw value Roadmap sent
     * @param llmAllowed effective AI permission: the node decision when it froze one, otherwise
     *     the pinned version, always vetoed by the course cohort
     * @param gradingMode who grades the attempts of the pinned version
     * @param aiRoles AI roles the node granted, or null when the challenge evaluator stays
     */
    public record ProvisioningTerms(
            Instant deadline,
            boolean lifeAtStake,
            ItemReservationPolicy itemPolicy,
            TimeLimitAction onTimeLimit,
            Boolean isExam,
            boolean llmAllowed,
            GradingMode gradingMode,
            List<String> aiRoles) {

        /** Backward-compatible constructor without the node AI roles.
         * @param initialDeadline effective deadline
         * @param initialLifeAtStake whether a life is at stake
         * @param initialItemPolicy item reservation rules
         * @param initialOnTimeLimit effective action at the time limit
         * @param initialIsExam Roadmap's exam flag
         * @param initialLlmAllowed effective AI permission
         * @param initialGradingMode who grades the attempts
         */
        public ProvisioningTerms(Instant initialDeadline, boolean initialLifeAtStake,
                ItemReservationPolicy initialItemPolicy, TimeLimitAction initialOnTimeLimit,
                Boolean initialIsExam, boolean initialLlmAllowed, GradingMode initialGradingMode) {
            this(initialDeadline, initialLifeAtStake, initialItemPolicy, initialOnTimeLimit,
                    initialIsExam, initialLlmAllowed, initialGradingMode, null);
        }

        /** Backward-compatible constructor without a grading mode.
         * @param initialDeadline effective deadline
         * @param initialLifeAtStake whether a life is at stake
         * @param initialItemPolicy item reservation rules
         * @param initialOnTimeLimit effective action at the time limit
         * @param initialIsExam Roadmap's exam flag
         * @param initialLlmAllowed effective AI permission
         */
        public ProvisioningTerms(Instant initialDeadline, boolean initialLifeAtStake,
                ItemReservationPolicy initialItemPolicy, TimeLimitAction initialOnTimeLimit,
                Boolean initialIsExam, boolean initialLlmAllowed) {
            this(initialDeadline, initialLifeAtStake, initialItemPolicy, initialOnTimeLimit,
                    initialIsExam, initialLlmAllowed, null);
        }

        /** Backward-compatible constructor without an AI permission.
         * @param initialDeadline effective deadline
         * @param initialLifeAtStake whether a life is at stake
         * @param initialItemPolicy item reservation rules
         * @param initialOnTimeLimit effective action at the time limit
         * @param initialIsExam Roadmap's exam flag
         */
        public ProvisioningTerms(Instant initialDeadline, boolean initialLifeAtStake,
                ItemReservationPolicy initialItemPolicy, TimeLimitAction initialOnTimeLimit,
                Boolean initialIsExam) {
            this(initialDeadline, initialLifeAtStake, initialItemPolicy, initialOnTimeLimit,
                    initialIsExam, false);
        }

        /** Backward-compatible constructor without Roadmap exam metadata or AI permission.
         * @param initialDeadline effective deadline
         * @param initialLifeAtStake whether a life is at stake
         * @param initialItemPolicy item reservation rules
         * @param initialOnTimeLimit effective action at the time limit
         */
        public ProvisioningTerms(Instant initialDeadline, boolean initialLifeAtStake,
                ItemReservationPolicy initialItemPolicy, TimeLimitAction initialOnTimeLimit) {
            this(initialDeadline, initialLifeAtStake, initialItemPolicy, initialOnTimeLimit,
                    null, false);
        }
    }
}
