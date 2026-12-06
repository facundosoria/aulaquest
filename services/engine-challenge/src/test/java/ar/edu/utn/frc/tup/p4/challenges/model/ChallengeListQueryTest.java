package ar.edu.utn.frc.tup.p4.challenges.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Defaults of the optional list query parameters. */
class ChallengeListQueryTest {

    @Test
    void absentFlagsAreFalseAndAbsentTextAndContentStayAbsent() {
        ChallengeListQuery query = new ChallengeListQuery(null, null, null, null, null);

        assertThat(query.includeArchived()).isFalse();
        assertThat(query.mandatoryOnly()).isFalse();
        assertThat(query.search()).isNull();
        assertThat(query.hasContent()).isNull();
    }

    @Test
    void explicitValuesAreKept() {
        ChallengeListQuery query = new ChallengeListQuery(true, "recursion", true, false, null);

        assertThat(query.includeArchived()).isTrue();
        assertThat(query.mandatoryOnly()).isTrue();
        assertThat(query.search()).isEqualTo("recursion");
        assertThat(query.hasContent()).isFalse();
    }

    @Test
    void anExplicitFalseFlagStaysFalseAndIsNotMistakenForAbsent() {
        ChallengeListQuery query = new ChallengeListQuery(false, null, false, true, null);

        assertThat(query.includeArchived()).isFalse();
        assertThat(query.mandatoryOnly()).isFalse();
        assertThat(query.hasContent()).isTrue();
    }
}
