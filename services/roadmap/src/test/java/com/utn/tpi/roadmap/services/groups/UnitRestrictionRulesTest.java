package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.DateWindow;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reglas de acceso por comisión y fecha de un objetivo de Courses: la
 * semántica {@code ALL}/{@code ANY} de T-10.1 §4 y la ventana {@code DATE}
 * inclusiva-exclusiva de §3.6.
 */
class UnitRestrictionRulesTest {

    private static final UUID GROUP_2W1 = UUID.randomUUID();

    private static final UUID GROUP_2W2 = UUID.randomUUID();

    private static final UUID GROUP_2W3 = UUID.randomUUID();

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 15, 12, 0);

    @Test
    @DisplayName("sin condiciones el objetivo es general y no lee comisiones")
    void noConditionsIsGeneral() {
        assertThat(UnitRestrictionRules.evaluate(SectionGroupRestriction.NONE, throwingGroups(), NOW))
                .isEqualTo(UnitAccess.ALLOWED);
    }

    @Test
    @DisplayName("ANY alcanza con una comisión del alumno")
    void anyGroupAlcanzaConUnaComision() {
        SectionGroupRestriction restriction = groupRestriction(Operator.ANY, GROUP_2W1, GROUP_2W2);

        assertThat(UnitRestrictionRules.evaluate(restriction, groups(GROUP_2W2), NOW))
                .isEqualTo(UnitAccess.ALLOWED);
        assertThat(UnitRestrictionRules.evaluate(restriction, groups(GROUP_2W3), NOW))
                .isEqualTo(UnitAccess.GROUP_RESTRICTED);
    }

    @Test
    @DisplayName("ALL combina los grupos con OR y la fecha con AND")
    void allCombinesGroupsWithOrAndDateWithAnd() {
        SectionGroupRestriction restriction = groupRestriction(Operator.ALL, GROUP_2W1, GROUP_2W2);
        restriction = new SectionGroupRestriction(Operator.ALL, List.of(GROUP_2W1, GROUP_2W2),
                List.of(new DateWindow(NOW.minusDays(1), NOW.plusDays(1))));
        assertThat(UnitRestrictionRules.evaluate(restriction, groups(GROUP_2W1), NOW))
                .isEqualTo(UnitAccess.ALLOWED);
        SectionGroupRestriction outside = new SectionGroupRestriction(Operator.ALL, List.of(GROUP_2W1, GROUP_2W2),
                List.of(new DateWindow(null, NOW.minusDays(1))));
        assertThat(UnitRestrictionRules.evaluate(outside, groups(GROUP_2W1), NOW))
                .isEqualTo(UnitAccess.DATE_RESTRICTED);
        assertThat(UnitRestrictionRules.evaluate(restriction, groups(GROUP_2W3), NOW))
                .isEqualTo(UnitAccess.GROUP_RESTRICTED);
    }

    @Test
    @DisplayName("ANY agrupa grupos como una condición frente a fechas")
    void anyGroupsCountAsOneCondition() {
        SectionGroupRestriction restriction = new SectionGroupRestriction(Operator.ANY,
                List.of(GROUP_2W1, GROUP_2W2), List.of(new DateWindow(null, NOW.minusDays(1))));
        assertThat(UnitRestrictionRules.evaluate(restriction, groups(GROUP_2W2), NOW))
                .isEqualTo(UnitAccess.ALLOWED);
        assertThat(UnitRestrictionRules.evaluate(restriction, groups(GROUP_2W3), NOW))
                .isEqualTo(UnitAccess.DATE_RESTRICTED);
        SectionGroupRestriction inside = new SectionGroupRestriction(Operator.ANY,
                List.of(GROUP_2W1, GROUP_2W2), List.of(new DateWindow(NOW.minusDays(1), NOW.plusDays(1))));
        assertThat(UnitRestrictionRules.evaluate(inside, groups(GROUP_2W3), NOW))
                .isEqualTo(UnitAccess.ALLOWED);
    }

    @Test
    @DisplayName("la apertura es inclusiva: ahora mismo la ventana está abierta")
    void openingIsInclusive() {
        SectionGroupRestriction restriction = dateRestriction(Operator.ALL,
                new DateWindow(NOW, null));

        assertThat(UnitRestrictionRules.evaluate(restriction, throwingGroups(), NOW))
                .isEqualTo(UnitAccess.ALLOWED);
    }

    @Test
    @DisplayName("el cierre es exclusivo: en el instante de cierre la ventana ya no está abierta")
    void closingIsExclusive() {
        assertThat(UnitRestrictionRules.evaluate(dateRestriction(Operator.ALL, new DateWindow(null, NOW)),
                throwingGroups(), NOW)).isEqualTo(UnitAccess.DATE_RESTRICTED);
        assertThat(UnitRestrictionRules.evaluate(
                dateRestriction(Operator.ALL, new DateWindow(null, NOW.plusNanos(1))),
                throwingGroups(), NOW)).isEqualTo(UnitAccess.ALLOWED);
    }

    @Test
    @DisplayName("fuera de la ventana por abajo o por arriba bloquea por fecha")
    void outsideTheWindowBlocksByDate() {
        assertThat(UnitRestrictionRules.evaluate(
                dateRestriction(Operator.ALL, new DateWindow(NOW.plusDays(1), null)),
                throwingGroups(), NOW)).isEqualTo(UnitAccess.DATE_RESTRICTED);
        assertThat(UnitRestrictionRules.evaluate(
                dateRestriction(Operator.ALL, new DateWindow(null, NOW.minusDays(1))),
                throwingGroups(), NOW)).isEqualTo(UnitAccess.DATE_RESTRICTED);
    }

    @Test
    @DisplayName("ALL con comisión cumplida y fecha vencida bloquea por fecha")
    void allWithGroupOkDateFailBlocksByDate() {
        SectionGroupRestriction restriction = new SectionGroupRestriction(Operator.ALL, List.of(GROUP_2W1),
                List.of(new DateWindow(null, NOW.minusDays(1))));

        assertThat(UnitRestrictionRules.evaluate(restriction, groups(GROUP_2W1), NOW))
                .isEqualTo(UnitAccess.DATE_RESTRICTED);
    }

    @Test
    @DisplayName("ALL con comisión incumplida y fecha abierta bloquea por comisión")
    void allWithGroupFailDateOkBlocksByGroup() {
        SectionGroupRestriction restriction = new SectionGroupRestriction(Operator.ALL, List.of(GROUP_2W1),
                List.of(new DateWindow(null, NOW.plusDays(1))));

        assertThat(UnitRestrictionRules.evaluate(restriction, groups(GROUP_2W2), NOW))
                .isEqualTo(UnitAccess.GROUP_RESTRICTED);
    }

    @Test
    @DisplayName("ANY lo cumple la comisión aunque la fecha esté vencida")
    void anyIsSatisfiedByTheGroupEvenIfDateExpired() {
        SectionGroupRestriction restriction = new SectionGroupRestriction(Operator.ANY, List.of(GROUP_2W1),
                List.of(new DateWindow(null, NOW.minusDays(1))));

        assertThat(UnitRestrictionRules.evaluate(restriction, groups(GROUP_2W1), NOW))
                .isEqualTo(UnitAccess.ALLOWED);
    }

    @Test
    @DisplayName("ANY lo cumple la fecha aunque falte la comisión")
    void anyIsSatisfiedByTheDateEvenWithoutTheGroup() {
        SectionGroupRestriction restriction = new SectionGroupRestriction(Operator.ANY, List.of(GROUP_2W1),
                List.of(new DateWindow(null, NOW.plusDays(1))));

        assertThat(UnitRestrictionRules.evaluate(restriction, groups(GROUP_2W2), NOW))
                .isEqualTo(UnitAccess.ALLOWED);
    }

    @Test
    @DisplayName("ANY con las dos familias incumplidas informa la fecha")
    void anyWithBothFamiliesUnmetBlocksByDate() {
        SectionGroupRestriction restriction = new SectionGroupRestriction(Operator.ANY, List.of(GROUP_2W1),
                List.of(new DateWindow(null, NOW.minusDays(1))));

        assertThat(UnitRestrictionRules.evaluate(restriction, groups(GROUP_2W2), NOW))
                .isEqualTo(UnitAccess.DATE_RESTRICTED);
    }

    @Test
    @DisplayName("una condición solo DATE no lee las comisiones del alumno")
    void dateOnlyNeverReadsGroups() {
        assertThat(UnitRestrictionRules.evaluate(
                dateRestriction(Operator.ANY, new DateWindow(NOW.minusDays(1), NOW.plusDays(1))),
                throwingGroups(), NOW)).isEqualTo(UnitAccess.ALLOWED);

        assertThat(UnitRestrictionRules.evaluate(
                dateRestriction(Operator.ANY, new DateWindow(NOW.plusDays(1), null)),
                throwingGroups(), NOW)).isEqualTo(UnitAccess.DATE_RESTRICTED);
    }

    private static SectionGroupRestriction groupRestriction(Operator operator, UUID... groupIds) {
        return new SectionGroupRestriction(operator, List.of(groupIds));
    }

    private static SectionGroupRestriction dateRestriction(Operator operator, DateWindow window) {
        return new SectionGroupRestriction(operator, List.of(), List.of(window));
    }

    private static Supplier<Set<UUID>> groups(UUID... groupIds) {
        return () -> Set.of(groupIds);
    }

    private static Supplier<Set<UUID>> throwingGroups() {
        return () -> {
            throw new AssertionError("no debía leer las comisiones del alumno");
        };
    }
}
