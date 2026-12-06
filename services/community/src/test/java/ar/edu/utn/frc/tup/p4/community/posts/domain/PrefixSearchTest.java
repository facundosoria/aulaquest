package ar.edu.utn.frc.tup.p4.community.posts.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Splitting of a feed query into "everything before the last word" and the last word as a prefix. */
class PrefixSearchTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "transac|''|transac",
        "spring arra|'spring '|arra",
        "spring   arra|'spring   '|arra",
        "Excepción|''|Excepción",
        "ñandú|''|ñandú",
        "año 2024|'año '|2024",
        "(transac|''|transac",
        "transac)|''|transac",
        "spring sec?|'spring '|sec",
        "\"spring boot\" arr|'\"spring boot\" '|arr",
        "-spring arra|'-spring '|arra"})
    void theLastWordBecomesThePrefix(final String query, final String head, final String word) {
        final Optional<PrefixSearch> result = PrefixSearch.of(query);

        assertThat(result).isPresent();
        assertThat(result.get().head()).isEqualTo(head);
        assertThat(result.get().word()).isEqualTo(word);
        assertThat(result.get().tsquery()).isEqualTo(word + ":*");
    }

    @Test
    void anOrBeforeTheLastWordIsDroppedFromTheHeadSoTheWordStandsOnItsOwn() {
        assertThat(PrefixSearch.of("spring or arra")).hasValueSatisfying(search -> {
            assertThat(search.head()).isEmpty();
            assertThat(search.word()).isEqualTo("arra");
        });
        assertThat(PrefixSearch.of("spring OR arra")).hasValueSatisfying(search -> assertThat(search.head()).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "-secu", "spring -secu", "\"spring boo", "\"spring boot\" \"arr", "\"spring boot\"", "spring boot\"",
        "spring foo-bar", "spring a_b", "spring it's", "foo.bar"})
    void noPrefixWhenTheLastWordIsExcludedQuotedOrCompound(final String query) {
        assertThat(PrefixSearch.of(query)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"&", "|", "!", ":*", "()", "'", "spring &", "spring !", "spring :*", "spring <->", "-", "spring -",
        "...", "\\", "spring \\"})
    void noPrefixWhenNothingIsLeftAfterSanitizing(final String query) {
        assertThat(PrefixSearch.of(query)).isEmpty();
    }

    @Test
    void decomposedAccentsAreNormalizedBeforeSanitizing() {
        assertThat(PrefixSearch.of("transacci\u006f\u0301")).hasValueSatisfying(search ->
                assertThat(search.word()).isEqualTo("transacci\u00f3"));
    }
}
