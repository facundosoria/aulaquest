package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.dto.AttemptEligibility;
import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeIntro;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ChallengeItemPolicyResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AllowedItemEffect;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads, before an attempt opens, the item rules its reservation would follow (#489). It reuses
 * the opening's own rules ({@link VersionItemPolicy} and {@link NodeItemPolicyRules}) with the
 * node decisions the Roadmap gate reports, so what the student is promised and what Accounting
 * reserves never drift apart. Nothing is reserved or created.
 */
@SuppressWarnings("PMD.CommentSize")
public class ChallengeItemPolicyQuery {
    /** Published-challenge, organization and enrollment checks shared with the introduction. */
    private final ChallengeIntro introductions;
    /** Active attempts and the item rules they froze. */
    private final AttemptOpeningTransactions transactions;
    /** Roadmap gate that reports the node decisions. */
    private final AttemptOpeningOperations operations;
    /** Whether node-level item decisions override the version. */
    private final NodeOverrideProperties nodeOverrides;

    /**
     * Creates the query.
     * @param intro published-challenge and enrollment checks
     * @param openingTransactions active attempts and their frozen item rules
     * @param openingOperations Roadmap gate
     * @param overrides configured node override switches
     */
    public ChallengeItemPolicyQuery(ChallengeIntro intro, AttemptOpeningTransactions openingTransactions,
            AttemptOpeningOperations openingOperations, NodeOverrideProperties overrides) {
        this.introductions = intro;
        this.transactions = openingTransactions;
        this.operations = openingOperations;
        this.nodeOverrides = overrides;
    }

    /**
     * Item rules the student's next (or running) attempt follows.
     * An attempt already open keeps the rules it froze, so resuming it promises those.
     * @param courseId course the challenge is opened from
     * @param challengeId challenge identity
     * @param nodeId Roadmap node the attempt opens from, or null to read the version rules only
     * @param caller person with its organization
     * @param student whether the caller is checked as a student
     * @return the item rules, with Accounting effect codes
     */
    public ChallengeItemPolicyResponse read(UUID courseId, UUID challengeId, UUID nodeId,
            CurrentUser caller, boolean student) {
        ChallengeVersionEntity version = introductions.publishedVersion(courseId, challengeId, caller, student);
        Optional<AttemptEntity> active = transactions.findActive(
                caller.organizationId(), caller.id(), challengeId, courseId);
        if (active.isPresent()) {
            AttemptEntity attempt = active.get();
            return response(transactions.itemReservationPolicy(attempt), attempt.isExam());
        }
        ItemReservationPolicy versionPolicy = VersionItemPolicy.of(version);
        if (nodeId == null) {
            return response(versionPolicy, false);
        }
        AttemptEligibility eligibility = operations.previewEligibility(caller.id(), courseId, nodeId);
        NodeCustomParameters node = eligibility.nodeParametersOrNone();
        boolean exam = AttemptOpeningService.isExamAttempt(eligibility);
        ItemReservationPolicy effective = NodeItemPolicyRules.itemPolicy(versionPolicy, null,
                node.itemsAllowed(), frozenItemTypes(node), nodeOverrides.isItemsEnabled(), exam);
        return response(effective, exam);
    }

    /**
     * Node list as the opening freezes it: only a node that restricts the types reports one.
     * @param node node parameters reported by the gate
     * @return comma-separated item types, or null when the node does not restrict them
     */
    private static String frozenItemTypes(NodeCustomParameters node) {
        return node.restrictsItemTypes() ? String.join(",", node.allowedItemTypes()) : null;
    }

    private static ChallengeItemPolicyResponse response(ItemReservationPolicy policy, boolean exam) {
        List<String> effects = policy.itemsAllowed() ? accountingCodes(policy.allowedEffects()) : List.of();
        return new ChallengeItemPolicyResponse(policy.itemsAllowed(), effects,
                policy.itemsAllowed() ? policy.maxItemsPerAttempt() : null, exam);
    }

    /**
     * Authoring aliases (SHIELD, BOOST_XP...) travel as the codes Accounting uses, without
     * duplicates, so the client applies Accounting's own selection rules to them.
     * @param effects effects in any vocabulary
     * @return Accounting effect codes in first-seen order
     */
    private static List<String> accountingCodes(List<String> effects) {
        if (effects == null) {
            return List.of();
        }
        return effects.stream()
                .filter(effect -> effect != null && !effect.isBlank())
                .map(effect -> AllowedItemEffect.find(effect)
                        .map(AllowedItemEffect::accountingCode)
                        .orElseGet(() -> effect.trim().toUpperCase(Locale.ROOT)))
                .distinct()
                .toList();
    }
}
