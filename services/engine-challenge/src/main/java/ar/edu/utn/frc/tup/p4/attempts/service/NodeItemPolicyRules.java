package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import java.util.Arrays;
import java.util.List;

/**
 * Item selection rules a reservation follows, from the frozen node overrides.
 *
 * <p>A node that explicitly enables items ({@code nodeItemsAllowed == TRUE}) with a non-empty
 * list overrides the pinned version for that node only: its list replaces the version's, even
 * when the version has items off or a narrower list. The maximum per attempt is the version's
 * when the version allows items; otherwise {@link ChallengeSettings#MAX_ITEMS_PER_ATTEMPT}, the
 * engine's per-attempt ceiling (the settings default itself is unbounded, so it is not used).
 * An exam never gets the override: the Motor is the last barrier, so an explicit enable on an
 * exam attempt or node disables items instead.</p>
 *
 * <p>Without that explicit enable (switch absent or the list alone), a frozen node list only
 * restricts the pinned version: the reserved types are the ones both allow. An empty node list
 * or a FALSE switch forbids every item, and a student who declined gets none.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class NodeItemPolicyRules {

    private NodeItemPolicyRules() {
    }

    /** Resolves the item selection rules in force for a reservation. An explicit
     * node enable with a list replaces the version's rules; otherwise the node list is
     * intersected with the version's own rules.
     * @param versionPolicy base item policy of the pinned version
     * @param attempt attempt carrying the frozen node overrides
     * @param nodeOverrideEnabled whether the node item override applies
     * @return item selection rules for Accounting
     */
    public static ItemReservationPolicy itemPolicy(
            ItemReservationPolicy versionPolicy, AttemptEntity attempt,
            boolean nodeOverrideEnabled) {
        if (attempt == null) {
            return versionPolicy;
        }
        boolean exam = attempt.isExam() || Boolean.TRUE.equals(attempt.getNodeExamMode());
        return itemPolicy(versionPolicy, attempt.getItemsDeclined(), attempt.getNodeItemsAllowed(),
                attempt.getNodeAllowedItemTypes(), nodeOverrideEnabled, exam);
    }

    /** Same as the exam-aware overload for a non-exam attempt.
     * @param versionPolicy base item policy of the version
     * @param itemsDeclined whether the student enters without items, or null when unknown
     * @param nodeItemsAllowed the node switch, or null when the version applies
     * @param nodeAllowedItemTypes the node list as frozen (comma-separated), or null for none
     * @param nodeOverrideEnabled whether the node item override applies
     * @return item selection rules for Accounting
     */
    public static ItemReservationPolicy itemPolicy(
            ItemReservationPolicy versionPolicy, Boolean itemsDeclined, Boolean nodeItemsAllowed,
            String nodeAllowedItemTypes, boolean nodeOverrideEnabled) {
        return itemPolicy(versionPolicy, itemsDeclined, nodeItemsAllowed, nodeAllowedItemTypes,
                nodeOverrideEnabled, false);
    }

    /** Resolves the item selection rules from the node decisions themselves, so a read made
     * before the attempt exists answers exactly what the reservation will follow (#489).
     * @param versionPolicy base item policy of the version
     * @param itemsDeclined whether the student enters without items, or null when unknown
     * @param nodeItemsAllowed the node switch, or null when the version applies
     * @param nodeAllowedItemTypes the node list as frozen (comma-separated), or null for none
     * @param nodeOverrideEnabled whether the node item override applies
     * @param exam whether the attempt is an exam, which never takes the explicit enable
     * @return item selection rules for Accounting
     */
    public static ItemReservationPolicy itemPolicy(
            ItemReservationPolicy versionPolicy, Boolean itemsDeclined, Boolean nodeItemsAllowed,
            String nodeAllowedItemTypes, boolean nodeOverrideEnabled, boolean exam) {
        if (Boolean.TRUE.equals(itemsDeclined)) {
            return ItemReservationPolicy.disabled();
        }
        if (!nodeOverrideEnabled) {
            // Before this change the frozen list already narrowed the version; only the
            // node's own on/off switch is new, so it stays out of this path.
            return withFrozenTypes(versionPolicy, nodeAllowedItemTypes);
        }
        if (Boolean.FALSE.equals(nodeItemsAllowed)) {
            return ItemReservationPolicy.disabled();
        }
        List<String> nodeTypes = frozenItemTypes(nodeAllowedItemTypes);
        if (Boolean.TRUE.equals(nodeItemsAllowed) && nodeTypes != null && !nodeTypes.isEmpty()) {
            if (exam) {
                return ItemReservationPolicy.disabled();
            }
            // Explicit teacher override: the node list replaces the version's, no intersection.
            return new ItemReservationPolicy(true, nodeTypes, versionPolicy.itemsAllowed()
                    ? versionPolicy.maxItemsPerAttempt() : Integer.valueOf(ChallengeSettings.MAX_ITEMS_PER_ATTEMPT));
        }
        return withFrozenTypes(versionPolicy, nodeAllowedItemTypes);
    }

    /** Narrows the version policy with the frozen node list, if it reported one.
     * @param versionPolicy base item policy of the pinned version
     * @param nodeAllowedItemTypes the frozen node list, or null when the node reported none
     * @return the version policy narrowed to the node list
     */
    private static ItemReservationPolicy withFrozenTypes(
            ItemReservationPolicy versionPolicy, String nodeAllowedItemTypes) {
        List<String> nodeTypes = frozenItemTypes(nodeAllowedItemTypes);
        if (nodeTypes == null) {
            return versionPolicy;
        }
        if (nodeTypes.isEmpty()) {
            return ItemReservationPolicy.disabled();
        }
        if (!versionPolicy.itemsAllowed()) {
            return ItemReservationPolicy.disabled();
        }
        List<String> effective = intersect(nodeTypes, versionPolicy);
        boolean allowed = !effective.isEmpty();
        return new ItemReservationPolicy(
                allowed, allowed ? effective : List.of(), versionPolicy.maxItemsPerAttempt());
    }

    /** Splits the frozen node list.
     * @param nodeAllowedItemTypes the frozen node list, or null when the node reported none
     * @return the reported types, or null when the node reported none
     */
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    private static List<String> frozenItemTypes(String nodeAllowedItemTypes) {
        if (nodeAllowedItemTypes == null) {
            return null;
        }
        return Arrays.stream(nodeAllowedItemTypes.split(","))
                .map(String::trim)
                .filter(type -> !type.isBlank())
                .toList();
    }

    /** Keeps only the node types the version also allows.
     * @param nodeTypes item types the node reported
     * @param versionPolicy item policy of the pinned version
     * @return the types both the node and the version allow
     */
    private static List<String> intersect(
            List<String> nodeTypes, ItemReservationPolicy versionPolicy) {
        return nodeTypes.stream()
                .filter(versionPolicy::permitsEffect)
                .toList();
    }
}
