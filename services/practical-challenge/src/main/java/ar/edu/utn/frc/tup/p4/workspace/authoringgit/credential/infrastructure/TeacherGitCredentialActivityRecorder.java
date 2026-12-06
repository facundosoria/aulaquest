package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityChange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityReason;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityRecorder;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Writes the immutable teacher Git history. A Git operation event runs in its
 * own transaction so a failed audit never reverts an already accepted Git
 * operation; a lifecycle event joins the metadata transaction that produced it.
 * No secret, hash, pack, ref, body, IP or user agent reaches this class.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitCredentialActivityRecorder implements TeacherGitActivityRecorder {

    /** Safe technical logger, never fed with request content. */
    private static final Logger LOG = LoggerFactory.getLogger(TeacherGitCredentialActivityRecorder.class);

    /** Empty change list serialization. */
    private static final String NO_CHANGES = "[]";

    /** Serializer of the change snapshots. */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** Bounded attempts to persist a Git operation event. */
    private static final int MAX_ATTEMPTS = 3;

    /** Credentials, source of the binding snapshot. */
    private final TeacherGitAuthorizationJpaRepository authorizations;

    /** Challenges, source of the authoritative organization. */
    private final PracticalChallengeJpaRepository challenges;

    /** Groups, source of the name snapshot. */
    private final TeacherGitCredentialGroupJpaRepository groups;

    /** Activity rows. */
    private final TeacherGitCredentialActivityJpaRepository activities;

    /** Time source. */
    private final Clock clock;

    /** One independent transaction per audit attempt. */
    private final TransactionTemplate newTransaction;

    /**
     * Creates the recorder.
     * @param authorizationRepository credentials
     * @param challengeRepository challenges
     * @param groupRepository groups
     * @param activityRepository activity rows
     * @param timeSource time source
     * @param transactionManager transaction manager backing the independent audit transactions
     */
    public TeacherGitCredentialActivityRecorder(TeacherGitAuthorizationJpaRepository authorizationRepository,
            PracticalChallengeJpaRepository challengeRepository,
            TeacherGitCredentialGroupJpaRepository groupRepository,
            TeacherGitCredentialActivityJpaRepository activityRepository, Clock timeSource,
            PlatformTransactionManager transactionManager) {
        this.authorizations = authorizationRepository;
        this.challenges = challengeRepository;
        this.groups = groupRepository;
        this.activities = activityRepository;
        this.clock = timeSource;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void recordGitOperation(UUID authorizationId, TeacherGitActivityAction action,
            TeacherGitActivityOutcome outcome, TeacherGitActivityReason reason) {
        DataAccessException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                newTransaction.executeWithoutResult(status -> authorizations.findById(authorizationId)
                        .ifPresent(authorization -> recordCredential(authorization, action, outcome, reason,
                                List.of(), clock.instant())));
                return;
            } catch (DataAccessException unavailable) {
                last = unavailable;
            }
        }
        LOG.warn("Teacher Git audit row could not be persisted for a Git operation after {} attempts: {}",
                MAX_ATTEMPTS, last == null ? "unknown" : last.getClass().getSimpleName());
    }

    /**
     * Records a lifecycle event of a known credential.
     * @param authorization the credential
     * @param action lifecycle action
     * @param outcome observed result
     * @param reason closed reason, or {@code null}
     * @param changes field changes, empty for a non-edit action
     * @param now occurrence instant
     */
    public void recordCredential(TeacherGitAuthorizationEntity authorization, TeacherGitActivityAction action,
            TeacherGitActivityOutcome outcome, TeacherGitActivityReason reason,
            List<TeacherGitActivityChange> changes, Instant now) {
        UUID organizationId = challenges.findById(authorization.getChallengeId())
                .map(challenge -> challenge.getOrganizationId()).orElse(null);
        if (organizationId == null) {
            return;
        }
        String groupName = authorization.getGroupId() == null ? null
                : groups.findById(authorization.getGroupId()).map(TeacherGitCredentialGroupEntity::getName)
                        .orElse(null);
        activities.save(TeacherGitCredentialActivityEntity.builder()
                .eventId(UUID.randomUUID())
                .organizationId(organizationId)
                .ownerUserId(authorization.getOwnerUserId())
                .occurredAt(now)
                .authorizationId(authorization.getId())
                .challengeId(authorization.getChallengeId())
                .deviceLabel(authorization.getDeviceLabel())
                .groupId(authorization.getGroupId())
                .groupName(groupName)
                .action(action)
                .outcome(outcome)
                .reasonCode(reason)
                .changes(toJson(changes))
                .build());
    }

    /**
     * Records a group-level lifecycle event.
     * @param organizationId authoritative organization
     * @param ownerUserId professor that owns the group
     * @param group the group snapshot
     * @param action lifecycle action
     * @param changes field changes, empty when not an edit
     * @param now occurrence instant
     */
    public void recordGroup(UUID organizationId, String ownerUserId, TeacherGitCredentialGroupEntity group,
            TeacherGitActivityAction action, List<TeacherGitActivityChange> changes, Instant now) {
        activities.save(TeacherGitCredentialActivityEntity.builder()
                .eventId(UUID.randomUUID())
                .organizationId(organizationId)
                .ownerUserId(ownerUserId)
                .occurredAt(now)
                .groupId(group.getId())
                .groupName(group.getName())
                .action(action)
                .outcome(TeacherGitActivityOutcome.SUCCEEDED)
                .changes(toJson(changes))
                .build());
    }

    private static String toJson(List<TeacherGitActivityChange> changes) {
        return changes == null || changes.isEmpty() ? NO_CHANGES : MAPPER.writeValueAsString(changes);
    }
}
