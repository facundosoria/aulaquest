package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** HU-44 (T-44.1): regla de visibilidad de una unidad en la vista de una comisión. */
class GroupVisibilityRulesTest {

    private static final UUID GROUP_2W1 = UUID.randomUUID();

    private static final UUID GROUP_2W2 = UUID.randomUUID();

    private static final UUID GROUP_2W3 = UUID.randomUUID();

    @Test
    @DisplayName("una unidad sin restricción por comisión la ven todas")
    void unrestrictedUnitIsVisibleInEveryGroup() {
        assertThat(GroupVisibilityRules.isVisibleIn(GROUP_2W1, SectionGroupRestriction.NONE))
                .isTrue();
        assertThat(GroupVisibilityRules.isVisibleIn(GROUP_2W2,
                new SectionGroupRestriction(Operator.ANY, List.of()))).isTrue();
    }

    @Test
    @DisplayName("una unidad de una comisión se ve en esa comisión y no en otra")
    void unitOfAGroupIsVisibleOnlyThere() {
        SectionGroupRestriction only2w1 = new SectionGroupRestriction(Operator.ALL, List.of(GROUP_2W1));
        assertThat(GroupVisibilityRules.isVisibleIn(GROUP_2W1, only2w1)).isTrue();
        assertThat(GroupVisibilityRules.isVisibleIn(GROUP_2W2, only2w1)).isFalse();
    }

    @Test
    @DisplayName("con ANY alcanza con que la comisión sea una de las exigidas")
    void anyNeedsTheGroupToBeOneOfTheRequired() {
        SectionGroupRestriction either = new SectionGroupRestriction(Operator.ANY, List.of(GROUP_2W1, GROUP_2W2));

        assertThat(GroupVisibilityRules.isVisibleIn(GROUP_2W1, either)).isTrue();
        assertThat(GroupVisibilityRules.isVisibleIn(GROUP_2W3, either)).isFalse();
    }

    @Test
    @DisplayName("con ALL se ve en cada comisión exigida aunque el alumno pertenezca a una sola")
    void allGroupConditionsAreOrForGroupVisibility() {
        SectionGroupRestriction both = new SectionGroupRestriction(Operator.ALL, List.of(GROUP_2W1, GROUP_2W2));

        assertThat(GroupVisibilityRules.isVisibleIn(GROUP_2W1, both)).isTrue();
        assertThat(GroupVisibilityRules.isVisibleIn(GROUP_2W2, both)).isTrue();
        assertThat(GroupVisibilityRules.isVisibleIn(GROUP_2W3, both)).isFalse();
    }
}
