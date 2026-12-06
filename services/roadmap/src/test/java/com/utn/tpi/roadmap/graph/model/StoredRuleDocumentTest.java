package com.utn.tpi.roadmap.graph.model;

import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StoredRuleDocumentTest {
    @Test
    void roundTripsNestedMixedTypedAndLegacyLeavesAndXpWithoutPruning() {
        RuleGroup tree = new RuleGroup(PrerequisiteMode.OR, 100L, List.of(
                RuleGroup.and(new RuleLeaf(UUID.randomUUID(), RuleElementType.SECTION)),
                RuleGroup.leaf(UUID.randomUUID())));
        String document = StoredRuleDocument.encode(tree);
        assertThat(document).contains("min_xp", "element_id", "element_type").doesNotContain("minXp");
        assertThat(StoredRuleDocument.decode(document)).isEqualTo(tree);
    }

    @Test
    void aClearedTreeRemovesItsOldProperty() {
        assertThat(StoredRuleDocument.encode(null)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.5", "-0.5", "100.0", "1e2", "\"100\"", "\"\"", "\" \"",
            "true", "9223372036854775808"})
    void rejectsMistypedXpBeforeItCanBecomeATruncatedOrCoercedThreshold(String literal) {
        String document = "{\"op\":\"AND\",\"min_xp\":" + literal + ",\"operands\":[]}";
        assertThatThrownBy(() -> StoredRuleDocument.decode(document)).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.5", "-0.5", "100.0", "1e2", "\"100\"", "\"\"", "\" \"",
            "true", "9223372036854775808"})
    void rejectsMistypedXpInNestedGroupsAsWellAsAtTheRoot(String literal) {
        String document = "{\"op\":\"OR\",\"operands\":[{\"op\":\"AND\",\"min_xp\":"
                + literal + ",\"operands\":[]}]}";
        assertThatThrownBy(() -> StoredRuleDocument.decode(document)).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, 1L, 9007199254740993L, Long.MAX_VALUE})
    void preservesValidIntegerThresholdsExactlyIncludingLongBoundaries(long xp) {
        RuleGroup expected = new RuleGroup(PrerequisiteMode.AND, xp, List.of());
        assertThat(StoredRuleDocument.decode(StoredRuleDocument.encode(expected))).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "{", "{}", "null", "[]", "{\"op\":\"AND\"}",
            "{\"op\":\"AND\",\"operands\":[{}]}",
            "{\"op\":\"AND\",\"min_xp\":-1,\"operands\":[]}"})
    void missingOrMalformedDocumentsNeverBecomeUnrestrictedRules(String document) {
        assertThatThrownBy(() -> StoredRuleDocument.decode(document)).isInstanceOf(RuntimeException.class);
    }
}
