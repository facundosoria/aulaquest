package com.utn.tpi.roadmap.dtos;

import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionPrerequisites;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.services.groups.GroupSelection;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * T-36.3: una unidad oculta en Courses llega al docente marcada y nunca al
 * alumno, tenga o no una comisión elegida.
 */
class GraphDtosVisibilityTest {

    private final SectionResponse shown = section(true);

    private final SectionResponse hidden = section(false);

    private final RoadmapResponse roadmap = new RoadmapResponse(UUID.randomUUID(), UUID.randomUUID(), false,
            null, List.of(shown, hidden));

    @Test
    @DisplayName("el docente recibe la unidad oculta, marcada como no visible")
    void theTeacherKeepsTheHiddenUnitMarked() {
        assertThat(roadmap.sections()).extracting(SectionResponse::visible).containsExactly(true, false);
    }

    @Test
    @DisplayName("el alumno sin comisión elegida no recibe la unidad oculta")
    void visibleOnlyLeavesOutTheHiddenUnit() {
        assertThat(roadmap.visibleOnly().sections()).containsExactly(shown);
    }

    @Test
    @DisplayName("con comisión, la unidad oculta tampoco llega aunque la comisión la incluya")
    void forGroupLeavesOutTheHiddenUnitEvenWhenTheGroupHasIt() {
        GroupSelection selection = new GroupSelection(List.of(), UUID.randomUUID(),
                Set.of(shown.id(), hidden.id()));

        assertThat(roadmap.forGroup(selection).sections()).containsExactly(shown);
    }

    @Test
    @DisplayName("el staff que filtra por comisión ve sus unidades, ocultas incluidas")
    void forStaffGroupKeepsTheHiddenUnitsOfTheGroup() {
        SectionResponse otherGroup = section(true);
        RoadmapResponse three = new RoadmapResponse(roadmap.id(), roadmap.courseCohortId(), false,
                null, List.of(shown, hidden, otherGroup));

        RoadmapResponse filtered = three.forStaffGroup(Set.of(shown.id(), hidden.id()));

        assertThat(filtered.sections()).containsExactly(shown, hidden);
        assertThat(filtered.groupSelection()).isNull();
    }

    private static SectionResponse section(boolean visible) {
        return new SectionResponse(UUID.randomUUID(), "Unidad", 1, visible, null,
                new SectionPrerequisites(PrerequisiteMode.AND, List.of()), List.of());
    }
}
