package ar.edu.utn.frc.tup.p4.community.posts.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class FeedFilterDomainTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID FORUM_ID = UUID.randomUUID();

    @Test
    @DisplayName("offset computes correct offset 0 for first page")
    void offset_computesCorrectOffsetForFirstPage() {
        final FeedFilter filter = new FeedFilter(COHORT_ID, FORUM_ID, FeedTab.RECENT, List.of("java"), "query", 0, 20, FeedAuthorScope.ALL);
        assertThat(filter.offset()).isEqualTo(0L);
    }

    @Test
    @DisplayName("offset computes correct offset for subsequent pages")
    void offset_computesCorrectOffsetForSubsequentPages() {
        final FeedFilter filter = new FeedFilter(COHORT_ID, FORUM_ID, FeedTab.POPULAR, null, null, 5, 20, FeedAuthorScope.ALL);
        assertThat(filter.offset()).isEqualTo(100L);
    }

    @Test
    @DisplayName("offset handles large page indices without integer overflow")
    void offset_handlesLargePageIndicesWithoutIntegerOverflow() {
        final FeedFilter filter = new FeedFilter(COHORT_ID, null, FeedTab.RECENT, null, null, 3_000_000, 1_000, FeedAuthorScope.STUDENTS);
        assertThat(filter.offset()).isEqualTo(3_000_000_000L);
    }

    @Test
    @DisplayName("record components retain equality and hashcode semantics")
    void recordComponents_retainEqualityAndHashcode() {
        final FeedFilter filter1 = new FeedFilter(COHORT_ID, FORUM_ID, FeedTab.FEATURED, List.of("spring"), "test", 1, 10, FeedAuthorScope.STUDENTS);
        final FeedFilter filter2 = new FeedFilter(COHORT_ID, FORUM_ID, FeedTab.FEATURED, List.of("spring"), "test", 1, 10, FeedAuthorScope.STUDENTS);
        final FeedFilter filterDifferent = new FeedFilter(COHORT_ID, null, FeedTab.POPULAR, null, null, 0, 20, FeedAuthorScope.ALL);

        assertThat(filter1).isEqualTo(filter2);
        assertThat(filter1.hashCode()).isEqualTo(filter2.hashCode());
        assertThat(filter1).isNotEqualTo(filterDifferent);
    }

    @Test
    @DisplayName("FeedAuthorScope fromParam resolves null to ALL and students to STUDENTS")
    void feedAuthorScope_fromParamResolution() {
        assertThat(FeedAuthorScope.fromParam(null)).isEqualTo(FeedAuthorScope.ALL);
        assertThat(FeedAuthorScope.fromParam("students")).isEqualTo(FeedAuthorScope.STUDENTS);
    }

    @ParameterizedTest
    @ValueSource(strings = {"teachers", "me", "all", "STUDENTS", "other", ""})
    @DisplayName("FeedAuthorScope fromParam throws IllegalArgumentException on unknown scope")
    void feedAuthorScope_invalidValue_throwsIllegalArgumentException(final String invalidScope) {
        assertThatThrownBy(() -> FeedAuthorScope.fromParam(invalidScope))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown author scope");
    }

    @ParameterizedTest
    @CsvSource({
            "popular, POPULAR",
            "recent, RECENT",
            "unanswered, UNANSWERED",
            "answered, ANSWERED",
            "featured, FEATURED",
            "resolutions, RESOLUTIONS"
    })
    @DisplayName("FeedTab fromParam resolves string tab name case-insensitively")
    void feedTab_fromParam_isCaseInsensitive(final String input, final FeedTab expected) {
        assertThat(FeedTab.fromParam(input)).isEqualTo(expected);
        assertThat(FeedTab.fromParam(input.toUpperCase())).isEqualTo(expected);
    }
}
