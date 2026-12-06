package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regla (c): contención de alcances de visibilidad. Un prerrequisito cubre al
 * nodo que lo exige cuando todo alumno que ve el nodo ve también el
 * prerrequisito. Semántica {@code ANY}/{@code ALL} de {@link GroupVisibilityRules}.
 */
class NodeVisibilityScopeTest {

    private static final UUID G1 = UUID.randomUUID();

    private static final UUID G2 = UUID.randomUUID();

    private static final UUID G3 = UUID.randomUUID();

    private static NodeVisibilityScope any(UUID... groups) {
        return NodeVisibilityScope.of(List.of(new SectionGroupRestriction(Operator.ANY, List.of(groups))));
    }

    private static NodeVisibilityScope all(UUID... groups) {
        return NodeVisibilityScope.of(List.of(new SectionGroupRestriction(Operator.ALL, List.of(groups))));
    }

    @Test
    @DisplayName("lo general cubre lo restringido; lo restringido no cubre lo general")
    void universalCoversEverythingButNotTheOtherWay() {
        assertThat(NodeVisibilityScope.universal().covers(any(G1))).isTrue();
        assertThat(NodeVisibilityScope.universal().covers(all(G1, G2))).isTrue();
        assertThat(any(G1).covers(NodeVisibilityScope.universal())).isFalse();
        assertThat(all(G1, G2).covers(NodeVisibilityScope.universal())).isFalse();
    }

    @Test
    @DisplayName("mismo alcance se cubre a sí mismo")
    void identicalScopesCoverEachOther() {
        assertThat(any(G1, G2).covers(any(G1, G2))).isTrue();
        assertThat(all(G1, G2).covers(all(G1, G2))).isTrue();
    }

    @Test
    @DisplayName("ANY requiere que el prerrequisito alcance a todas las comisiones del dependiente")
    void anyMustReachEveryDependentGroup() {
        assertThat(any(G1, G2).covers(any(G1))).isTrue();
        assertThat(any(G1).covers(any(G1, G2))).isFalse();
        assertThat(any(G1).covers(any(G2))).isFalse();
    }

    @Test
    @DisplayName("ALL es más estricto que ANY: exige que el dependiente fuerce todas las comisiones")
    void allIsStrongerThanAny() {
        assertThat(any(G1, G2).covers(all(G1, G2))).isTrue();
        assertThat(any(G1).covers(all(G1))).isTrue();
        assertThat(all(G1).covers(any(G1))).isTrue();
        assertThat(all(G1, G2).covers(any(G1, G2))).isFalse();
    }

    @Test
    @DisplayName("un prerrequisito no resuelto nunca cubre a un dependiente alcanzable")
    void unresolvedPrerequisiteNeverCovers() {
        assertThat(NodeVisibilityScope.unresolved().covers(NodeVisibilityScope.universal())).isFalse();
        assertThat(NodeVisibilityScope.unresolved().covers(any(G1))).isFalse();
    }

    @Test
    @DisplayName("un dependiente no resuelto no exige nada: la arista es vacua")
    void unresolvedDependentIsAlwaysCovered() {
        assertThat(any(G1).covers(NodeVisibilityScope.unresolved())).isTrue();
        assertThat(NodeVisibilityScope.unresolved().covers(NodeVisibilityScope.unresolved())).isTrue();
    }

    @Test
    @DisplayName("una restricción sin condiciones GROUP no restringe el alcance (DATE no cuenta)")
    void dateOnlyRestrictionIsGeneral() {
        SectionGroupRestriction dateOnly = new SectionGroupRestriction(Operator.ALL, List.of());
        assertThat(NodeVisibilityScope.of(List.of(dateOnly))).isEqualTo(NodeVisibilityScope.universal());
    }

    @Test
    @DisplayName("ofTargets combina sección y actividad: el alumno tiene que cumplir ambas")
    void combinedTargetsRequireBothSectionAndActivity() {
        Map<UUID, SectionGroupRestriction> sections = Map.of(G1, new SectionGroupRestriction(Operator.ANY, List.of(G1)));
        Map<UUID, SectionGroupRestriction> activities =
                Map.of(G2, new SectionGroupRestriction(Operator.ANY, List.of(G2)));
        NodeVisibilityScope activityIsG2 = NodeVisibilityScope.ofTargets(G1, G2, sections, activities);

        NodeVisibilityScope activityIsG1 = NodeVisibilityScope.ofTargets(G1, G1, sections,
                Map.of(G1, new SectionGroupRestriction(Operator.ANY, List.of(G1))));
        assertThat(activityIsG2.covers(activityIsG1)).isFalse();

        assertThat(NodeVisibilityScope.ofTargets(G1, G2, sections, activities)
                .covers(NodeVisibilityScope.ofTargets(G1, G2, sections, activities))).isTrue();
    }

    @Test
    @DisplayName("ofTargets marca no resuelto solo cuando Courses no reconoce la sección; una actividad desconocida no")
    void unresolvedTargetIsUnreachable() {
        assertThat(NodeVisibilityScope.ofTargets(G1, null, Map.of(), Map.of()))
                .isEqualTo(NodeVisibilityScope.unresolved());
        assertThat(NodeVisibilityScope.ofTargets(null, G2, Map.of(),
                Map.of(G2, new SectionGroupRestriction(Operator.ANY, List.of(G3)))))
                .isNotEqualTo(NodeVisibilityScope.unresolved());
        // Una actividad que Courses no reconoce es "sin restricción", no un nodo inalcanzable.
        assertThat(NodeVisibilityScope.ofTargets(null, G2, Map.of(), Map.of()))
                .isEqualTo(NodeVisibilityScope.universal());
    }

    @Test
    @DisplayName("un dependiente general no cubre a un prerrequisito restringido a otra comisión")
    void generalDependentNeedsGeneralPrerequisite() {
        assertThat(any(G3).covers(NodeVisibilityScope.universal())).isFalse();
        assertThat(NodeVisibilityScope.universal().covers(NodeVisibilityScope.universal())).isTrue();
    }
}
