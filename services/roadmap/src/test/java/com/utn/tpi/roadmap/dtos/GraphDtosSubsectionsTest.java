package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.Roadmap;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.services.groups.GroupSelection;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * T-58.2 (HU-58 CA6): el roadmap manda solo las raíces en {@code sections} y
 * cada subsección viaja dentro de su padre. Así el front de hoy sigue
 * dibujando una isla por raíz, y la vista del alumno filtra las zonas con la
 * misma regla que las unidades.
 */
@DisplayName("Subsecciones en los DTOs del roadmap")
class GraphDtosSubsectionsTest {

    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());

    private final UUID roadmapId = UUID.randomUUID();

    private final Section first = root("Unidad 1", 1);

    private final Section second = root("Unidad 2", 2);

    // Las posiciones de las zonas son relativas a sus hermanas: repiten las de las raíces.
    private final Section zoneB = child("Zona B", 2, first);

    private final Section zoneA = child("Zona A", 1, first);

    private final Section zoneOfSecond = child("Zona C", 1, second);

    @Nested
    @DisplayName("roadmap anidado")
    class Nesting {

        @Test
        void sectionsOnlyCarriesTheRoots() {
            RoadmapResponse response = roadmapOf(first, zoneA, zoneB, second, zoneOfSecond);

            assertThat(response.sections()).extracting(SectionResponse::id)
                    .containsExactly(first.getId(), second.getId());
        }

        @Test
        void eachRootCarriesItsOwnSubsectionsInTheOrderOfTheModel() {
            RoadmapResponse response = roadmapOf(first, zoneA, zoneB, second, zoneOfSecond);

            assertThat(response.sections().get(0).subsections()).extracting(SectionResponse::name)
                    .containsExactly("Zona A", "Zona B");
            assertThat(response.sections().get(1).subsections()).extracting(SectionResponse::name)
                    .containsExactly("Zona C");
        }

        @Test
        void aSubsectionPointsToItsParentAndHasNoSubsectionsOfItsOwn() {
            SectionResponse nested = roadmapOf(first, zoneA).sections().get(0).subsections().get(0);

            assertThat(nested.parentSectionId()).isEqualTo(first.getId());
            assertThat(nested.subsections()).isEmpty();
        }

        @Test
        void aRootWithoutSubsectionsAnswersAnEmptyListAndNoParent() {
            SectionResponse lonely = roadmapOf(second).sections().get(0);

            assertThat(lonely.parentSectionId()).isNull();
            assertThat(lonely.subsections()).isEmpty();
        }

        @Test
        void aSubsectionKeepsItsOwnUnitRules() {
            RoadmapResponse response = RoadmapResponse.from(model(first, second, zoneOfSecond), Map.of(),
                    Map.of(zoneOfSecond.getId(), List.of(first.getId())));

            SectionResponse nested = response.sections().get(1).subsections().get(0);
            assertThat(nested.rules().prerequisiteSectionIds()).containsExactly(first.getId());
        }

        @Test
        void aRoadmapWithoutSubsectionsLooksLikeBefore() {
            RoadmapResponse response = roadmapOf(first, second);

            assertThat(response.sections()).extracting(SectionResponse::name)
                    .containsExactly("Unidad 1", "Unidad 2");
            assertThat(response.sections()).allSatisfy(section -> assertThat(section.subsections()).isEmpty());
        }
    }

    @Nested
    @DisplayName("JSON")
    class Wire {

        @Test
        void theSubsectionTravelsNestedWithItsParentInSnakeCase() throws Exception {
            JsonNode body = json.valueToTree(roadmapOf(first, zoneA));

            JsonNode root = body.get("sections").get(0);
            assertThat(root.get("parent_section_id").isNull()).isTrue();
            assertThat(root.get("subsections").get(0).get("id").asText()).isEqualTo(zoneA.getId().toString());
            assertThat(root.get("subsections").get(0).get("parent_section_id").asText())
                    .isEqualTo(first.getId().toString());
            assertThat(root.has("parentSectionId")).isFalse();
        }

        @Test
        void theRequestReadsTheParentFromSnakeCase() throws Exception {
            UUID parent = UUID.randomUUID();

            SectionRequest request = json.readValue(
                    "{\"name\":\"Zona A\",\"sort_order\":1,\"parent_section_id\":\"" + parent + "\"}",
                    SectionRequest.class);

            assertThat(request.parentSectionId()).isEqualTo(parent);
        }

        @Test
        void aRequestWithoutParentIsARoot() throws Exception {
            SectionRequest request = json.readValue("{\"name\":\"Unidad\",\"sort_order\":1}", SectionRequest.class);

            assertThat(request.parentSectionId()).isNull();
        }
    }

    @Nested
    @DisplayName("vista del alumno")
    class StudentView {

        private final Section hiddenZone = Section.builder().id(UUID.randomUUID()).parentSectionId(first.getId())
                .name("Zona oculta").sortOrder(3).visible(false).prerequisiteMode(PrerequisiteMode.AND)
                .nodes(List.of()).build();

        @Test
        void visibleOnlyLeavesOutAHiddenSubsection() {
            RoadmapResponse response = roadmapOf(first, zoneA, hiddenZone).visibleOnly();

            assertThat(response.sections().get(0).subsections()).extracting(SectionResponse::name)
                    .containsExactly("Zona A");
        }

        @Test
        void forGroupKeepsOnlyTheSubsectionsOfTheGroupView() {
            GroupSelection selection = new GroupSelection(List.of(), UUID.randomUUID(),
                    Set.of(first.getId(), zoneA.getId(), hiddenZone.getId()));

            RoadmapResponse response = roadmapOf(first, zoneA, zoneB, hiddenZone).forGroup(selection);

            assertThat(response.sections().get(0).subsections()).extracting(SectionResponse::name)
                    .containsExactly("Zona A");
        }

        @Test
        void aHiddenParentTakesItsSubsectionsAwayWithIt() {
            Section hiddenRoot = Section.builder().id(UUID.randomUUID()).name("Oculta").sortOrder(3)
                    .visible(false).prerequisiteMode(PrerequisiteMode.AND).nodes(List.of()).build();
            Section zoneOfHidden = child("Zona de la oculta", 1, hiddenRoot);

            RoadmapResponse response = roadmapOf(first, hiddenRoot, zoneOfHidden).visibleOnly();

            assertThat(response.sections()).extracting(SectionResponse::id).containsExactly(first.getId());
        }
    }

    private RoadmapResponse roadmapOf(Section... sections) {
        return RoadmapResponse.from(model(sections), Map.of());
    }

    private Roadmap model(Section... sections) {
        return Roadmap.builder().id(roadmapId).courseCohortId(UUID.randomUUID()).sections(List.of(sections)).build();
    }

    private static Section root(String name, int sortOrder) {
        return Section.builder().id(UUID.randomUUID()).name(name).sortOrder(sortOrder)
                .prerequisiteMode(PrerequisiteMode.AND).nodes(List.of()).build();
    }

    private static Section child(String name, int sortOrder, Section parent) {
        return Section.builder().id(UUID.randomUUID()).parentSectionId(parent.getId()).name(name)
                .sortOrder(sortOrder).prerequisiteMode(PrerequisiteMode.AND).nodes(List.of()).build();
    }
}
