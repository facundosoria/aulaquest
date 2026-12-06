package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.dto.AttemptEligibility;
import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeIntro;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ChallengeItemPolicyResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The item rules a student reads before opening an attempt (#489) must be the ones the opening
 * reserves with: the version rules narrowed by the node decisions of the Roadmap gate.
 */
@DisplayName("ChallengeItemPolicyQuery (#489)")
class ChallengeItemPolicyQueryTest {

    private static final UUID COURSE = UUID.fromString("48900000-0000-4000-8000-000000000001");
    private static final UUID CHALLENGE = UUID.fromString("48900000-0000-4000-8000-000000000002");
    private static final UUID NODE = UUID.fromString("48900000-0000-4000-8000-000000000003");
    private static final CurrentUser STUDENT = new CurrentUser(
            UUID.fromString("48900000-0000-4000-8000-000000000004"), false, TestOrganizations.TEST_ORGANIZATION);

    private ChallengeIntro intro;
    private AttemptOpeningTransactions transactions;
    private AttemptOpeningOperations operations;

    @BeforeEach
    void setUp() {
        intro = mock(ChallengeIntro.class);
        transactions = mock(AttemptOpeningTransactions.class);
        operations = mock(AttemptOpeningOperations.class);
        when(transactions.findActive(any(), any(), any(), any())).thenReturn(Optional.empty());
    }

    private ChallengeItemPolicyQuery query(boolean nodeOverride) {
        return new ChallengeItemPolicyQuery(intro, transactions, operations,
                new NodeOverrideProperties(true, nodeOverride));
    }

    private ChallengeItemPolicyQuery query() {
        return query(true);
    }

    private static ChallengeVersionEntity version(Boolean itemsAllowed, String effects, Integer max) {
        ChallengeVersionEntity version = new ChallengeVersionEntity();
        version.setChallengeId(CHALLENGE);
        version.setTitle("Binary search");
        version.setItemsAllowed(itemsAllowed);
        version.setAllowedItemEffects(effects);
        version.setMaxItemsPerAttempt(max);
        return version;
    }

    private void publishedVersion(ChallengeVersionEntity version) {
        when(intro.publishedVersion(COURSE, CHALLENGE, STUDENT, true)).thenReturn(version);
    }

    private void gate(NodeCustomParameters node, AttemptType type, Boolean exam) {
        when(operations.previewEligibility(STUDENT.id(), COURSE, NODE))
                .thenReturn(new AttemptEligibility(true, null, null, type, node, exam));
    }

    private static NodeCustomParameters node(List<String> types, Boolean itemsAllowed) {
        return new NodeCustomParameters(null, null, types, false, null, null, null, itemsAllowed);
    }

    private ChallengeItemPolicyResponse read() {
        return query().read(COURSE, CHALLENGE, NODE, STUDENT, true);
    }

    // ------------------------------------------------------------ version only

    @Nested
    @DisplayName("without node")
    class WithoutNode {

        @Test
        @DisplayName("a version without item settings allows every item with no limit")
        void legacyVersionAllowsEverything() {
            publishedVersion(version(null, null, null));

            ChallengeItemPolicyResponse policy = query().read(COURSE, CHALLENGE, null, STUDENT, true);

            assertThat(policy.itemsAllowed()).isTrue();
            assertThat(policy.allowedItemEffects()).isEmpty();
            assertThat(policy.maxItemsPerAttempt()).isNull();
            assertThat(policy.exam()).isFalse();
        }

        @Test
        @DisplayName("the version list and maximum travel as they are, in Accounting codes")
        void versionRulesTravel() {
            publishedVersion(version(true, "SHIELD,BOOST_COINS", 2));

            ChallengeItemPolicyResponse policy = query().read(COURSE, CHALLENGE, null, STUDENT, true);

            assertThat(policy.itemsAllowed()).isTrue();
            assertThat(policy.allowedItemEffects()).containsExactlyInAnyOrder("ABSORB_FAILURE", "BOOST_COINS");
            assertThat(policy.maxItemsPerAttempt()).isEqualTo(2);
        }

        @Test
        @DisplayName("a version that takes no items says so, with no effects and no maximum")
        void versionWithoutItems() {
            publishedVersion(version(false, null, null));

            ChallengeItemPolicyResponse policy = query().read(COURSE, CHALLENGE, null, STUDENT, true);

            assertThat(policy.itemsAllowed()).isFalse();
            assertThat(policy.allowedItemEffects()).isEmpty();
            assertThat(policy.maxItemsPerAttempt()).isNull();
        }

        @Test
        @DisplayName("without a node the Roadmap gate is not asked")
        void gateIsNotAsked() {
            publishedVersion(version(true, null, null));

            query().read(COURSE, CHALLENGE, null, STUDENT, true);

            verify(operations, never()).previewEligibility(any(), any(), any());
        }
    }

    // ------------------------------------------------------------ version x node matrix

    /** Version rules x node decisions, with the policy the opening reserves with. */
    static Stream<Arguments> matrix() {
        List<Arguments> cases = new ArrayList<>();
        // version items, version list, version max, node switch, node list, expected allowed, effects, max
        cases.add(Arguments.of(true, "", null, null, null, true, "", null));
        cases.add(Arguments.of(true, "", 3, null, null, true, "", 3));
        cases.add(Arguments.of(true, "SHIELD,BOOST_XP", 2, null, null, true, "ABSORB_FAILURE,BOOST_XP", 2));
        cases.add(Arguments.of(true, "SHIELD,BOOST_XP", 2, true, null, true, "ABSORB_FAILURE,BOOST_XP", 2));
        cases.add(Arguments.of(true, "SHIELD,BOOST_XP", 2, false, null, false, "", null));
        cases.add(Arguments.of(true, "", null, false, null, false, "", null));
        cases.add(Arguments.of(true, "SHIELD,BOOST_XP", 2, null, "", false, "", null));
        cases.add(Arguments.of(true, "SHIELD,BOOST_XP", 2, null, "SHIELD", true, "ABSORB_FAILURE", 2));
        cases.add(Arguments.of(true, "SHIELD,BOOST_XP", 2, null, "BOOST_COINS", false, "", null));
        cases.add(Arguments.of(true, "SHIELD,BOOST_XP", 1, true, "SHIELD,BOOST_COINS", true, "ABSORB_FAILURE,BOOST_COINS", 1));
        cases.add(Arguments.of(true, "", null, null, "BOOST_COINS", true, "BOOST_COINS", null));
        cases.add(Arguments.of(true, "", 2, true, "SHIELD,BOOST_XP", true, "ABSORB_FAILURE,BOOST_XP", 2));
        cases.add(Arguments.of(false, "", null, null, null, false, "", null));
        cases.add(Arguments.of(false, "", null, true, null, false, "", null));
        cases.add(Arguments.of(false, "", null, true, "SHIELD", true, "ABSORB_FAILURE", 3));
        cases.add(Arguments.of(false, "", null, null, "", false, "", null));
        return cases.stream();
    }

    @ParameterizedTest(name = "version {0}/[{1}]/max {2} x node switch {3}/[{4}] -> {5} [{6}] max {7}")
    @MethodSource("matrix")
    @DisplayName("the node narrows the version, and only an explicit enable with a list widens it")
    void nodeNarrowsTheVersion(boolean versionItems, String versionList, Integer versionMax,
            Boolean nodeSwitch, String nodeList, boolean allowed, String effects, Integer max) {
        publishedVersion(version(versionItems, versionList.isEmpty() ? null : versionList, versionMax));
        gate(node(nodeList == null ? null : split(nodeList), nodeSwitch), AttemptType.NORMAL, null);

        ChallengeItemPolicyResponse policy = read();

        assertThat(policy.itemsAllowed()).isEqualTo(allowed);
        assertThat(policy.allowedItemEffects()).containsExactlyInAnyOrderElementsOf(split(effects));
        assertThat(policy.maxItemsPerAttempt()).isEqualTo(max);
    }

    @ParameterizedTest(name = "version {0}/[{1}]/max {2} x node switch {3}/[{4}]")
    @MethodSource("matrix")
    @DisplayName("the read answers exactly the policy the opening reserves with for the same node")
    void readEqualsTheOpeningPolicy(boolean versionItems, String versionList, Integer versionMax,
            Boolean nodeSwitch, String nodeList) {
        ChallengeVersionEntity version = version(versionItems, versionList.isEmpty() ? null : versionList, versionMax);
        publishedVersion(version);
        gate(node(nodeList == null ? null : split(nodeList), nodeSwitch), AttemptType.NORMAL, null);
        AttemptEntity frozen = AttemptEntity.builder().effectiveRetries(0)
                .nodeItemsAllowed(nodeSwitch).nodeAllowedItemTypes(nodeList).build();

        ItemReservationPolicy opening = NodeItemPolicyRules.itemPolicy(VersionItemPolicy.of(version), frozen, true);
        ChallengeItemPolicyResponse read = read();

        assertThat(read.itemsAllowed()).isEqualTo(opening.itemsAllowed());
        assertThat(read.itemsAllowed() ? read.maxItemsPerAttempt() : null)
                .isEqualTo(opening.itemsAllowed() ? opening.maxItemsPerAttempt() : null);
        assertThat(read.allowedItemEffects()).hasSize(opening.itemsAllowed() ? opening.allowedEffects().size() : 0);
    }

    // ------------------------------------------------------------ node override switch off

    @Test
    @DisplayName("with the node override off, the node switch is ignored but its list still narrows")
    void overrideOffIgnoresTheSwitch() {
        publishedVersion(version(true, "SHIELD,BOOST_XP", 2));
        gate(node(List.of("SHIELD"), false), AttemptType.NORMAL, null);

        ChallengeItemPolicyResponse policy = query(false).read(COURSE, CHALLENGE, NODE, STUDENT, true);

        assertThat(policy.itemsAllowed()).isTrue();
        assertThat(policy.allowedItemEffects()).containsExactly("ABSORB_FAILURE");
    }

    @Test
    @DisplayName("with the node override on, the same switch turns the items off")
    void overrideOnHonoursTheSwitch() {
        publishedVersion(version(true, "SHIELD,BOOST_XP", 2));
        gate(node(List.of("SHIELD"), false), AttemptType.NORMAL, null);

        assertThat(query(true).read(COURSE, CHALLENGE, NODE, STUDENT, true).itemsAllowed()).isFalse();
    }

    // ------------------------------------------------------------ exam

    @ParameterizedTest(name = "type {0}, flag {1}, node exam mode {2} -> exam {3}")
    @CsvSource({
        "NORMAL, , false, false",
        "EXAM, , false, true",
        "NORMAL, true, false, true",
        "NORMAL, false, false, false",
        "NORMAL, , true, true",
        "LIVES, , false, false",
        ", , false, false"
    })
    @DisplayName("the exam flag follows the gate, as the opening decides it")
    void examFollowsTheGate(AttemptType type, Boolean flag, boolean examMode, boolean exam) {
        publishedVersion(version(true, null, null));
        gate(new NodeCustomParameters(null, null, null, examMode, null, null, null, null), type, flag);

        assertThat(read().exam()).isEqualTo(exam);
    }

    @Test
    @DisplayName("a gate that reports no node parameters leaves the version rules")
    void gateWithoutParameters() {
        publishedVersion(version(true, "BOOST_COINS", 1));
        when(operations.previewEligibility(STUDENT.id(), COURSE, NODE))
                .thenReturn(new AttemptEligibility(true, null, null, AttemptType.NORMAL));

        ChallengeItemPolicyResponse policy = read();

        assertThat(policy.itemsAllowed()).isTrue();
        assertThat(policy.allowedItemEffects()).containsExactly("BOOST_COINS");
        assertThat(policy.maxItemsPerAttempt()).isEqualTo(1);
    }

    @Test
    @DisplayName("the read never asks the gate as an opening, which would register a start in Roadmap")
    void theReadIsAPreviewNeverAnOpening() {
        publishedVersion(version(true, null, null));
        gate(node(null, null), AttemptType.NORMAL, null);

        read();

        verify(operations).previewEligibility(STUDENT.id(), COURSE, NODE);
        verify(operations, never()).checkEligibility(any(), any(), any());
    }

    @Test
    @DisplayName("a gate that refuses the opening still tells which items would enter")
    void ineligibleNodeStillAnswers() {
        publishedVersion(version(true, "BOOST_XP", 1));
        when(operations.previewEligibility(STUDENT.id(), COURSE, NODE))
                .thenReturn(new AttemptEligibility(false, "PREREQUISITES", null, AttemptType.NORMAL,
                        node(List.of("BOOST_XP"), true)));

        assertThat(read().allowedItemEffects()).containsExactly("BOOST_XP");
    }

    // ------------------------------------------------------------ attempt already open

    @Nested
    @DisplayName("with an attempt already open")
    class ActiveAttempt {

        private AttemptEntity active(boolean exam) {
            AttemptEntity attempt = AttemptEntity.builder().effectiveRetries(0).id(UUID.randomUUID()).build();
            attempt.setExam(exam);
            when(transactions.findActive(TestOrganizations.TEST_ORGANIZATION, STUDENT.id(), CHALLENGE, COURSE))
                    .thenReturn(Optional.of(attempt));
            return attempt;
        }

        @Test
        @DisplayName("answers the rules the attempt froze, without asking the gate")
        void answersTheFrozenRules() {
            publishedVersion(version(true, null, null));
            AttemptEntity attempt = active(false);
            when(transactions.itemReservationPolicy(attempt))
                    .thenReturn(new ItemReservationPolicy(true, List.of("SHIELD"), 1));

            ChallengeItemPolicyResponse policy = read();

            assertThat(policy.allowedItemEffects()).containsExactly("ABSORB_FAILURE");
            assertThat(policy.maxItemsPerAttempt()).isEqualTo(1);
            verify(operations, never()).previewEligibility(any(), any(), any());
        }

        @Test
        @DisplayName("an attempt opened without items answers that no item enters")
        void declinedAttempt() {
            publishedVersion(version(true, null, null));
            AttemptEntity attempt = active(false);
            when(transactions.itemReservationPolicy(attempt)).thenReturn(ItemReservationPolicy.disabled());

            ChallengeItemPolicyResponse policy = read();

            assertThat(policy.itemsAllowed()).isFalse();
            assertThat(policy.maxItemsPerAttempt()).isNull();
        }

        @ParameterizedTest(name = "exam {0}")
        @ValueSource(booleans = {true, false})
        @DisplayName("keeps the exam flag the attempt opened with")
        void keepsTheExamFlag(boolean exam) {
            publishedVersion(version(true, null, null));
            AttemptEntity attempt = active(exam);
            when(transactions.itemReservationPolicy(attempt)).thenReturn(ItemReservationPolicy.unrestricted());

            assertThat(read().exam()).isEqualTo(exam);
        }
    }

    // ------------------------------------------------------------ effect codes

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "SHIELD, ABSORB_FAILURE",
        "ABSORB_FAILURE, ABSORB_FAILURE",
        "BOOST_XP, BOOST_XP",
        "XP_MULTIPLIER, XP_MULTIPLIER",
        "BOOST_COINS, BOOST_COINS",
        "COIN_MULTIPLIER, COIN_MULTIPLIER",
        "shield, ABSORB_FAILURE",
        "MYSTERY, MYSTERY"
    })
    @DisplayName("each authoring effect travels as the Accounting code the reservation uses")
    void effectsTravelAsAccountingCodes(String authored, String code) {
        publishedVersion(version(true, null, null));
        when(transactions.findActive(any(), any(), any(), any())).thenReturn(Optional.of(
                AttemptEntity.builder().effectiveRetries(0).build()));
        when(transactions.itemReservationPolicy(any()))
                .thenReturn(new ItemReservationPolicy(true, List.of(authored), null));

        assertThat(read().allowedItemEffects()).containsExactly(code);
    }

    @Test
    @DisplayName("an alias and its code are listed once")
    void aliasAndCodeListedOnce() {
        publishedVersion(version(true, null, null));
        when(transactions.findActive(any(), any(), any(), any())).thenReturn(Optional.of(
                AttemptEntity.builder().effectiveRetries(0).build()));
        when(transactions.itemReservationPolicy(any()))
                .thenReturn(new ItemReservationPolicy(true, List.of("SHIELD", "ABSORB_FAILURE", " ", "BOOST_XP"), 2));

        assertThat(read().allowedItemEffects()).containsExactly("ABSORB_FAILURE", "BOOST_XP");
    }

    // ------------------------------------------------------------ access and failures

    @Test
    @DisplayName("a challenge that is not published, or of another organization, reads as missing")
    void unpublishedIsMissing() {
        when(intro.publishedVersion(COURSE, CHALLENGE, STUDENT, true))
                .thenThrow(new ChallengeNotFoundException(CHALLENGE));

        assertThatThrownBy(this::read).isInstanceOf(ChallengeNotFoundException.class);
        verify(operations, never()).previewEligibility(any(), any(), any());
    }

    @Test
    @DisplayName("a student outside the course is refused before anything else is read")
    void notEnrolledIsRefused() {
        when(intro.publishedVersion(COURSE, CHALLENGE, STUDENT, true))
                .thenThrow(new CourseAccessDeniedException("Student is not enrolled in the requested course"));

        assertThatThrownBy(this::read).isInstanceOf(CourseAccessDeniedException.class);
        verify(transactions, never()).findActive(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Roadmap being down fails the read instead of promising the version rules")
    void roadmapDownFails() {
        publishedVersion(version(true, null, null));
        when(operations.previewEligibility(STUDENT.id(), COURSE, NODE)).thenThrow(new RoadmapUnavailableException());

        assertThatThrownBy(this::read).isInstanceOf(RoadmapUnavailableException.class);
    }

    @Test
    @DisplayName("a professor is read without the student checks")
    void professorIsNotCheckedAsStudent() {
        when(intro.publishedVersion(COURSE, CHALLENGE, STUDENT, false)).thenReturn(version(true, "BOOST_XP", 1));

        ChallengeItemPolicyResponse policy = query().read(COURSE, CHALLENGE, null, STUDENT, false);

        assertThat(policy.allowedItemEffects()).containsExactly("BOOST_XP");
    }

    private static List<String> split(String list) {
        return list.isEmpty() ? List.of() : List.of(list.split(","));
    }
}
