package ar.edu.utn.frc.tup.p4.attempts.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** One reader of the stored items, shared by the closure event and the student views (issue #407). */
@DisplayName("StoredItems")
class StoredItemsTest {

    private static final String SHIELD = "11111111-1111-4111-8111-111111111111";
    private static final String BOOST = "22222222-2222-4222-8222-222222222222";

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", ",", " , "})
    @DisplayName("nothing stored reads as no items")
    void nothingStoredIsEmpty(String stored) {
        assertThat(StoredItems.ids(stored)).isEmpty();
    }

    @Test
    @DisplayName("instances keep the order Accounting reserved them in")
    void keepsTheStoredOrder() {
        assertThat(StoredItems.ids(BOOST + "," + SHIELD)).containsExactly(BOOST, SHIELD);
    }

    @Test
    @DisplayName("spaces around the separators are ignored")
    void ignoresSpaces() {
        assertThat(StoredItems.ids(" " + SHIELD + " ,  " + BOOST + " ")).containsExactly(SHIELD, BOOST);
    }

    @Test
    @DisplayName("an older row stored as a JSON array still reads")
    void readsAnOlderJsonArray() {
        assertThat(StoredItems.ids("[\"" + SHIELD + "\",\"" + BOOST + "\"]")).containsExactly(SHIELD, BOOST);
    }

    @Test
    @DisplayName("anything that is not an identifier is skipped, never sent to Accounting")
    void skipsWhatIsNotAnIdentifier() {
        assertThat(StoredItems.ids("not-an-id," + SHIELD + ",12345")).containsExactly(SHIELD);
    }

    @Test
    @DisplayName("a non-canonical identifier is skipped, like the closure event always did")
    void skipsNonCanonicalIdentifiers() {
        assertThat(StoredItems.ids("1-1-1-1-1," + SHIELD)).containsExactly(SHIELD);
    }

    @Test
    @DisplayName("every identifier read is a valid UUID")
    void everyIdentifierParses() {
        assertThat(StoredItems.ids(SHIELD + "," + BOOST)).allSatisfy(id ->
                assertThat(UUID.fromString(id).toString()).isEqualTo(id));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    @DisplayName("no stored effect reads as no effects")
    void noEffects(String stored) {
        assertThat(StoredItems.effects(stored)).isEmpty();
    }

    @Test
    @DisplayName("effects keep their order and skip empty positions")
    void effectsSkipEmptyPositions() {
        assertThat(StoredItems.effects("BOOST_XP, ,ABSORB_FAILURE,")).containsExactly("BOOST_XP", "ABSORB_FAILURE");
    }
}
