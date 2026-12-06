package ar.edu.utn.frc.tup.p4.community.moderation.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Unit test for {@link ModerationAction} domain enum rules.
 */
class ModerationActionTest {

    private static final Set<ModerationAction> REQUIRING_REASON = Set.of(
            ModerationAction.HIDE, ModerationAction.DUPLICATE, ModerationAction.CLOSE, ModerationAction.LOCK
    );

    private static final Set<ModerationAction> NOT_REQUIRING_REASON = Set.of(
            ModerationAction.RESTORE, ModerationAction.FEATURE, ModerationAction.REOPEN, ModerationAction.UNLOCK
    );

    @ParameterizedTest
    @EnumSource(value = ModerationAction.class, names = {"HIDE", "DUPLICATE", "CLOSE", "LOCK"})
    @DisplayName("sanction actions require a written justification reason")
    void sanctionActionsRequireReason(final ModerationAction action) {
        assertThat(action.requiresReason())
                .as("Action %s is a sanction and must require a reason", action)
                .isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = ModerationAction.class, names = {"RESTORE", "FEATURE", "REOPEN", "UNLOCK"})
    @DisplayName("reversible and feature actions do not require a written reason")
    void reversibleActionsDoNotRequireReason(final ModerationAction action) {
        assertThat(action.requiresReason())
                .as("Action %s is reversible and should not require a reason", action)
                .isFalse();
    }

    @Test
    @DisplayName("every moderation action is explicitly partitioned by requiresReason")
    void allActionsAreExplicitlyClassified() {
        final EnumSet<ModerationAction> union = EnumSet.copyOf(REQUIRING_REASON);
        union.addAll(NOT_REQUIRING_REASON);

        assertThat(union)
                .as("Union of classified actions must cover all actions in ModerationAction")
                .isEqualTo(EnumSet.allOf(ModerationAction.class));

        assertThat(REQUIRING_REASON)
                .as("An action cannot simultaneously require and not require a reason")
                .doesNotContainAnyElementsOf(NOT_REQUIRING_REASON);
    }
}
