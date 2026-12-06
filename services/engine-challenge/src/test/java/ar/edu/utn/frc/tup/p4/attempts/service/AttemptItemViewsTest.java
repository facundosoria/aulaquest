package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.attempts.model.StoredItems;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ReservedItemResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Items of an attempt as the opening and the result show them (issues #407 and #476). */
class AttemptItemViewsTest {
    private static final UUID SHIELD = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID BOOST = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private static AttemptEntity attempt(AttemptStatus status, String usedItems, String itemEffects) {
        AttemptEntity attempt = new AttemptEntity();
        attempt.setStatus(status);
        attempt.setUsedItems(usedItems);
        attempt.setItemEffects(itemEffects);
        return attempt;
    }

    private static AttemptEntity withLifeHold(AttemptEntity attempt) {
        attempt.setLifeHoldId(UUID.randomUUID().toString());
        return attempt;
    }

    @Test
    @DisplayName("Pairs each reserved instance with its effect, in reservation order")
    void pairsInstancesWithTheirEffects() {
        AttemptEntity attempt = attempt(AttemptStatus.STARTED, SHIELD + "," + BOOST, "ABSORB_FAILURE,BOOST_XP");

        assertThat(AttemptItemViews.reserved(attempt)).containsExactly(
                new ReservedItemResponse(SHIELD, "ABSORB_FAILURE"),
                new ReservedItemResponse(BOOST, "BOOST_XP"));
    }

    @Test
    @DisplayName("An attempt without reserved items answers an empty list, never null")
    void noItemsIsAnEmptyList() {
        assertThat(AttemptItemViews.reserved(attempt(AttemptStatus.STARTED, null, null))).isEmpty();
        assertThat(AttemptItemViews.reserved(attempt(AttemptStatus.STARTED, "", ""))).isEmpty();
        assertThat(AttemptItemViews.reserved(attempt(AttemptStatus.STARTED, "  ", null))).isEmpty();
    }

    @Test
    @DisplayName("When an effect is missing the instances are listed with an unknown effect")
    void missingEffectsAreLeftUnknown() {
        AttemptEntity attempt = attempt(AttemptStatus.STARTED, SHIELD + "," + BOOST, "ABSORB_FAILURE");

        assertThat(AttemptItemViews.reserved(attempt)).containsExactly(
                new ReservedItemResponse(SHIELD, null),
                new ReservedItemResponse(BOOST, null));
    }

    @Test
    @DisplayName("One instance reported with two effects keeps both effects unknown instead of guessing one")
    void oneInstanceWithTwoEffectsIsNotGuessed() {
        AttemptEntity attempt = attempt(AttemptStatus.STARTED, SHIELD.toString(), "BOOST_XP,ABSORB_FAILURE");

        assertThat(AttemptItemViews.reserved(attempt)).containsExactly(new ReservedItemResponse(SHIELD, null));
    }

    @Test
    @DisplayName("A missing effect in the middle never shifts another item's effect onto it")
    void aMissingEffectNeverShiftsAnotherOne() {
        UUID third = UUID.fromString("33333333-3333-4333-8333-333333333333");
        AttemptEntity attempt = attempt(AttemptStatus.STARTED, SHIELD + "," + BOOST + "," + third,
                "ABSORB_FAILURE,BOOST_XP");

        assertThat(AttemptItemViews.reserved(attempt)).extracting(ReservedItemResponse::itemEffect)
                .containsOnlyNulls();
    }

    @Test
    @DisplayName("Effects without instances are not reported as items")
    void effectsWithoutInstancesAreIgnored() {
        assertThat(AttemptItemViews.reserved(attempt(AttemptStatus.STARTED, null, "ABSORB_FAILURE"))).isEmpty();
    }

    @Test
    @DisplayName("Spaces and the wrapping characters of older rows are ignored")
    void toleratesSpacesAndWrappingCharacters() {
        AttemptEntity attempt = attempt(AttemptStatus.STARTED, "[\"" + SHIELD + "\", \"" + BOOST + "\"]",
                " ABSORB_FAILURE , BOOST_XP ");

        assertThat(AttemptItemViews.reserved(attempt)).containsExactly(
                new ReservedItemResponse(SHIELD, "ABSORB_FAILURE"),
                new ReservedItemResponse(BOOST, "BOOST_XP"));
    }

    @Test
    @DisplayName("A malformed instance is skipped, like the closure event does")
    void malformedInstancesAreSkipped() {
        AttemptEntity attempt = attempt(AttemptStatus.STARTED, "not-an-id," + SHIELD, "ABSORB_FAILURE");

        assertThat(AttemptItemViews.reserved(attempt))
                .containsExactly(new ReservedItemResponse(SHIELD, "ABSORB_FAILURE"));
    }

    @Test
    @DisplayName("A passed attempt consumed its other items but kept its shield (#476)")
    void passedAttemptKeepsItsShield() {
        AttemptEntity attempt = withLifeHold(attempt(AttemptStatus.COMPLETED, SHIELD + "," + BOOST,
                "ABSORB_FAILURE,BOOST_XP"));

        assertThat(AttemptItemViews.consumed(attempt, AcademicResultStatus.PASSED)).containsExactly(BOOST);
    }

    @Test
    @DisplayName("A failed attempt with a life at stake consumed its shield too (#476)")
    void failedAttemptWithALifeAtStakeConsumedItsShield() {
        AttemptEntity attempt = withLifeHold(attempt(AttemptStatus.COMPLETED, SHIELD + "," + BOOST,
                "ABSORB_FAILURE,BOOST_XP"));

        assertThat(AttemptItemViews.consumed(attempt, AcademicResultStatus.FAILED)).containsExactly(SHIELD, BOOST);
    }

    @Test
    @DisplayName("A failed attempt without a life at stake kept its shield (#476)")
    void failedAttemptWithoutALifeAtStakeKeptItsShield() {
        AttemptEntity attempt = attempt(AttemptStatus.COMPLETED, SHIELD + "," + BOOST, "ABSORB_FAILURE,BOOST_XP");

        assertThat(AttemptItemViews.consumed(attempt, AcademicResultStatus.FAILED)).containsExactly(BOOST);
    }

    @Test
    @DisplayName("A failed LLM attempt kept its shield even with a life hold: an LLM never puts a life at stake")
    void failedLlmAttemptKeptItsShield() {
        AttemptEntity attempt = withLifeHold(attempt(AttemptStatus.COMPLETED, SHIELD.toString(), "ABSORB_FAILURE"));
        attempt.setCategory(ChallengeCategory.LLM);

        assertThat(AttemptItemViews.consumed(attempt, AcademicResultStatus.FAILED)).isEmpty();
    }

    @Test
    @DisplayName("A recovery attempt consumed nothing: Accounting does not settle its items")
    void recoveryAttemptConsumedNothing() {
        AttemptEntity attempt = withLifeHold(attempt(AttemptStatus.COMPLETED, SHIELD + "," + BOOST,
                "ABSORB_FAILURE,BOOST_XP"));
        attempt.setCategory(ChallengeCategory.RECOVERY);

        assertThat(AttemptItemViews.consumed(attempt, AcademicResultStatus.FAILED)).isEmpty();
        assertThat(AttemptItemViews.consumed(attempt, AcademicResultStatus.PASSED)).isEmpty();
    }

    @Test
    @DisplayName("An attempt closed without a verdict consumed nothing: Accounting returns every item")
    void attemptClosedWithoutAVerdictConsumedNothing() {
        AttemptEntity attempt = withLifeHold(attempt(AttemptStatus.FAILED, SHIELD + "," + BOOST,
                "ABSORB_FAILURE,BOOST_XP"));

        assertThat(AttemptItemViews.consumed(attempt, null)).isEmpty();
    }

    @Test
    @DisplayName("An item whose effect is unknown is reported as consumed, because it cannot be told from a shield")
    void unknownEffectIsReportedAsConsumed() {
        AttemptEntity attempt = attempt(AttemptStatus.COMPLETED, SHIELD + "," + BOOST, "ABSORB_FAILURE");

        assertThat(AttemptItemViews.consumed(attempt, AcademicResultStatus.PASSED)).containsExactly(SHIELD, BOOST);
    }

    @Test
    @DisplayName("Consumed items read the same instances the closure event reports, skipping malformed ones")
    void readsTheSameInstancesAsTheClosureEvent() {
        String stored = "[\"" + SHIELD + "\",\"not-an-id\",\"" + BOOST + "\"]";
        AttemptEntity attempt = attempt(AttemptStatus.COMPLETED, stored, null);

        assertThat(AttemptItemViews.consumed(attempt, AcademicResultStatus.PASSED)).extracting(UUID::toString)
                .containsExactlyElementsOf(StoredItems.ids(stored));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = AttemptStatus.class, names = {"PROVISIONING", "STARTED", "SUBMITTED", "EVALUATING",
        "PENDING_MANUAL"})
    @DisplayName("An open attempt has consumed nothing yet")
    void openAttemptConsumedNothing(AttemptStatus status) {
        AttemptEntity attempt = withLifeHold(attempt(status, BOOST.toString(), "BOOST_XP"));

        assertThat(AttemptItemViews.consumed(attempt, null)).isEmpty();
    }

    @Test
    @DisplayName("A closed attempt without items consumed nothing")
    void closedAttemptWithoutItemsConsumedNothing() {
        assertThat(AttemptItemViews.consumed(attempt(AttemptStatus.COMPLETED, null, null),
                AcademicResultStatus.FAILED)).isEmpty();
    }
}
