package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Rules of the list filter that do not need a database. */
class ChallengeListFilterTest {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t", "\n", " \t\n "})
    void aBlankSearchRestrictsNothing(String blank) {
        ChallengeListFilter filter = new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, null, null, null, null, false, blank, false, null,
                null);

        assertThat(filter.search()).isNull();
    }

    @Test
    void theSearchIsTrimmedButKeepsItsInnerSpacesAndCase() {
        ChallengeListFilter filter = new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, null, null, null, null, false,
                "  Arboles   Binarios ", false, null, null);

        assertThat(filter.search()).isEqualTo("Arboles   Binarios");
    }

    @Test
    void equalFiltersAreInterchangeableForTheRepositoryStubs() {
        UUID author = UUID.randomUUID();

        assertThat(new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, author, null, null, null, false, null, false, null,
                null))
                .isEqualTo(new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, author, null, null, null, false, "  ", false, null,
                        null));
        assertThat(new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, author, null, null, null, false, null, false, null,
                null))
                .isNotEqualTo(new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, author, null, null, null, false, "x", false, null,
                        null));
        assertThat(new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, author, null, null, null, false, null, false, null,
                null))
                .isNotEqualTo(new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, author, null, null, null, false, null, true, null,
                        null));
        assertThat(new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, author, null, null, null, false, null, false, null,
                null))
                .isNotEqualTo(new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, author, null, null, null, false, null, false, false,
                        null));
        assertThat(new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, author, null, null, null, false, null, false, null,
                null))
                .isNotEqualTo(new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, author, null, null, null, false, null, false, null,
                        "cohort-1"));
    }
}
