package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRulesRequest;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationElement;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationRequest;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRelationRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.support.TypedRelationFixtures.TwoUnits;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.TypedRelationFixtures.contentNode;
import static com.utn.tpi.roadmap.support.TypedRelationFixtures.relation;
import static com.utn.tpi.roadmap.support.TypedRelationFixtures.twoUnits;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * T-65.5 (HU-65, DEC-021): relaciones con tipo guardadas en Postgres. Corre
 * contra H2 con las migraciones reales y el editor real para armar el roadmap;
 * cada caso usa su propia cohorte. Mismos dobles que {@code RoadmapRoutesTest},
 * así Spring reutiliza el contexto.
 */
@SpringBootTest
@DisplayName("TypedRelationService")
class TypedRelationServiceTest {

    @Autowired
    private TypedRelationService service;

    @Autowired
    private GraphService graph;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private NodeRelationRepository nodeRelations;

    @Autowired
    private NodePrerequisiteRepository nodePrerequisites;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private InventoryClient inventory;

    @MockitoBean
    private CourseGroupsClient groups;

    @MockitoBean
    private CourseRestrictionsClient restrictions;

    @MockitoBean
    private CourseParticipantsClient participants;

    private TwoUnits roadmap;

    @BeforeEach
    void setUp() {
        roadmap = twoUnits(graph, roadmaps, UUID.randomUUID());
    }

    @Nested
    @DisplayName("create")
    class Create {

        @ParameterizedTest(name = "guarda {0} entre dos nodos sin bloquear")
        @ValueSource(strings = {"recommends", "belongs_to", "related_to", "part_of"})
        void savesEachInformativeTypeBetweenNodes(String type) {
            RelationResponse created = service.create(roadmap.roadmapId(),
                    relation(roadmap.variables(), roadmap.loops(), type));

            assertThat(created.id()).isNotNull();
            assertThat(created.element()).isEqualTo(RelationElement.NODE);
            assertThat(created.sourceId()).isEqualTo(roadmap.variables());
            assertThat(created.targetId()).isEqualTo(roadmap.loops());
            assertThat(created.relationType()).isEqualTo(RelationType.fromValue(type));
            assertThat(created.affectsUnlock()).isFalse();
            assertThat(created.visible()).isTrue();
            assertThat(created.label()).isNull();
        }

        @Test
        void savesARelationBetweenTwoSections() {
            RelationResponse created = service.create(roadmap.roadmapId(),
                    relation(roadmap.firstSection(), roadmap.secondSection(), "part_of"));

            assertThat(created.element()).isEqualTo(RelationElement.SECTION);
            assertThat(created.relationType()).isEqualTo(RelationType.PART_OF);
        }

        @Test
        void neverCreatesAPrerequisiteSoTheTargetStaysUnblocked() {
            service.create(roadmap.roadmapId(), relation(roadmap.variables(), roadmap.loops(), "recommends"));

            assertThat(nodePrerequisites.findByNodeId(roadmap.loops())).isEmpty();
        }

        @Test
        void keepsTheLabelWithoutSurroundingSpacesAndTheChosenVisibility() {
            RelationResponse created = service.create(roadmap.roadmapId(), new RelationRequest(
                    roadmap.variables(), roadmap.loops(), "related_to", "  Ver también  ", false));

            assertThat(created.label()).isEqualTo("Ver también");
            assertThat(created.visible()).isFalse();
        }

        @Test
        void treatsABlankLabelAsNoLabel() {
            RelationResponse created = service.create(roadmap.roadmapId(), new RelationRequest(
                    roadmap.variables(), roadmap.loops(), "related_to", "   ", null));

            assertThat(created.label()).isNull();
            assertThat(created.visible()).isTrue();
        }

        @Test
        void acceptsTheSamePairWithAnotherTypeAndTheOppositeDirection() {
            service.create(roadmap.roadmapId(), relation(roadmap.variables(), roadmap.loops(), "related_to"));
            service.create(roadmap.roadmapId(), relation(roadmap.variables(), roadmap.loops(), "recommends"));
            service.create(roadmap.roadmapId(), relation(roadmap.loops(), roadmap.variables(), "related_to"));

            assertThat(nodeRelations.findByRoadmapIdOrderByCreatedAtAsc(roadmap.roadmapId())).hasSize(3);
        }

        @Test
        void restoresADeletedRelationWithItsNewLabelInsteadOfInsertingAnother() {
            UUID first = service.create(roadmap.roadmapId(),
                    relation(roadmap.variables(), roadmap.loops(), "belongs_to")).id();
            service.delete(roadmap.roadmapId(), first);

            RelationResponse again = service.create(roadmap.roadmapId(), new RelationRequest(
                    roadmap.variables(), roadmap.loops(), "belongs_to", "Tema de", false));

            assertThat(again.id()).isEqualTo(first);
            assertThat(again.label()).isEqualTo("Tema de");
            assertThat(again.visible()).isFalse();
        }

        @Test
        void rejectsRequiresBecauseItIsBuiltWithTheRules() {
            assertApiError(HttpStatus.BAD_REQUEST, "relation.requires-uses-rules", () -> service.create(
                    roadmap.roadmapId(), relation(roadmap.variables(), roadmap.loops(), "requires")));
            assertThat(nodePrerequisites.findByNodeId(roadmap.loops())).isEmpty();
        }

        @Test
        void rejectsATypeOutsideTheCatalog() {
            assertApiError(HttpStatus.BAD_REQUEST, "relation.type-unknown", () -> service.create(
                    roadmap.roadmapId(), relation(roadmap.variables(), roadmap.loops(), "causes")));
        }

        @Test
        void rejectsAPieceRelatedToItself() {
            assertApiError(HttpStatus.BAD_REQUEST, "relation.self", () -> service.create(
                    roadmap.roadmapId(), relation(roadmap.variables(), roadmap.variables(), "related_to")));
        }

        @Test
        void rejectsANodeWithASection() {
            assertApiError(HttpStatus.BAD_REQUEST, "relation.endpoints-invalid", () -> service.create(
                    roadmap.roadmapId(), relation(roadmap.variables(), roadmap.secondSection(), "part_of")));
        }

        @Test
        void rejectsANodeOfAnotherRoadmap() {
            TwoUnits other = twoUnits(graph, roadmaps, UUID.randomUUID());

            assertApiError(HttpStatus.BAD_REQUEST, "relation.endpoints-invalid", () -> service.create(
                    roadmap.roadmapId(), relation(roadmap.variables(), other.variables(), "related_to")));
        }

        @Test
        void rejectsAnUnknownPiece() {
            assertApiError(HttpStatus.BAD_REQUEST, "relation.endpoints-invalid", () -> service.create(
                    roadmap.roadmapId(), relation(roadmap.variables(), UUID.randomUUID(), "related_to")));
        }

        @Test
        void rejectsTheSameRelationTwice() {
            service.create(roadmap.roadmapId(), relation(roadmap.variables(), roadmap.loops(), "related_to"));

            assertApiError(HttpStatus.CONFLICT, "relation.duplicate", () -> service.create(
                    roadmap.roadmapId(), relation(roadmap.variables(), roadmap.loops(), "related_to")));
        }

        @Test
        void rejectsChangesOnAnArchivedCourse() {
            archive(roadmap.roadmapId());

            assertApiError(HttpStatus.CONFLICT, "course.archived", () -> service.create(
                    roadmap.roadmapId(), relation(roadmap.variables(), roadmap.loops(), "related_to")));
        }

        @Test
        void rejectsAnUnknownRoadmap() {
            assertApiError(HttpStatus.NOT_FOUND, "roadmap.not-found-by-id", () -> service.create(
                    UUID.randomUUID(), relation(roadmap.variables(), roadmap.loops(), "related_to")));
        }
    }

    @Nested
    @DisplayName("list")
    class ListRelations {

        @Test
        void isEmptyForARoadmapWithoutRelations() {
            assertThat(service.list(roadmap.roadmapId())).isEmpty();
        }

        @Test
        void showsANodePrerequisiteAsRequiresFromThePrerequisiteToTheNode() {
            graph.addPrerequisite(roadmap.loops(), roadmap.variables());

            List<RelationResponse> relations = service.list(roadmap.roadmapId());

            assertThat(relations).singleElement().satisfies(requires -> {
                assertThat(requires.relationType()).isEqualTo(RelationType.REQUIRES);
                assertThat(requires.element()).isEqualTo(RelationElement.NODE);
                assertThat(requires.sourceId()).isEqualTo(roadmap.variables());
                assertThat(requires.targetId()).isEqualTo(roadmap.loops());
                assertThat(requires.affectsUnlock()).isTrue();
            });
        }

        @Test
        void showsASectionPrerequisiteAsRequiresBetweenSections() {
            graph.updateSectionRules(roadmap.secondSection(),
                    new SectionRulesRequest(PrerequisiteMode.AND, List.of(roadmap.firstSection())));

            assertThat(service.list(roadmap.roadmapId())).singleElement().satisfies(requires -> {
                assertThat(requires.relationType()).isEqualTo(RelationType.REQUIRES);
                assertThat(requires.element()).isEqualTo(RelationElement.SECTION);
                assertThat(requires.sourceId()).isEqualTo(roadmap.firstSection());
                assertThat(requires.targetId()).isEqualTo(roadmap.secondSection());
            });
        }

        @Test
        void listsRequiresFirstAndThenTheInformativeRelationsInCreationOrder() {
            graph.addPrerequisite(roadmap.loops(), roadmap.variables());
            service.create(roadmap.roadmapId(), relation(roadmap.variables(), roadmap.loops(), "related_to"));
            service.create(roadmap.roadmapId(),
                    relation(roadmap.firstSection(), roadmap.secondSection(), "belongs_to"));

            assertThat(service.list(roadmap.roadmapId()))
                    .extracting(RelationResponse::relationType)
                    .containsExactly(RelationType.REQUIRES, RelationType.RELATED_TO, RelationType.BELONGS_TO);
        }

        @Test
        void hidesARelationWhoseNodeWasDeleted() {
            UUID extra = contentNode(graph, roadmap.firstSection(), "Funciones", 3);
            service.create(roadmap.roadmapId(), relation(roadmap.variables(), extra, "related_to"));

            graph.deleteNode(extra);

            assertThat(service.list(roadmap.roadmapId())).isEmpty();
        }

        @Test
        void doesNotMixRelationsOfAnotherRoadmap() {
            TwoUnits other = twoUnits(graph, roadmaps, UUID.randomUUID());
            service.create(other.roadmapId(), relation(other.variables(), other.loops(), "related_to"));

            assertThat(service.list(roadmap.roadmapId())).isEmpty();
        }

        @Test
        void rejectsAnUnknownRoadmap() {
            assertApiError(HttpStatus.NOT_FOUND, "roadmap.not-found-by-id", () -> service.list(UUID.randomUUID()));
        }
    }

    @Nested
    @DisplayName("delete")
    class Delete {

        @Test
        void removesANodeRelationFromTheList() {
            UUID id = service.create(roadmap.roadmapId(),
                    relation(roadmap.variables(), roadmap.loops(), "related_to")).id();

            service.delete(roadmap.roadmapId(), id);

            assertThat(service.list(roadmap.roadmapId())).isEmpty();
        }

        @Test
        void removesASectionRelationFromTheList() {
            UUID id = service.create(roadmap.roadmapId(),
                    relation(roadmap.firstSection(), roadmap.secondSection(), "part_of")).id();

            service.delete(roadmap.roadmapId(), id);

            assertThat(service.list(roadmap.roadmapId())).isEmpty();
        }

        @Test
        void doesNotDeleteARelationOfAnotherRoadmap() {
            TwoUnits other = twoUnits(graph, roadmaps, UUID.randomUUID());
            UUID foreign = service.create(other.roadmapId(),
                    relation(other.variables(), other.loops(), "related_to")).id();

            assertApiError(HttpStatus.NOT_FOUND, "relation.not-found",
                    () -> service.delete(roadmap.roadmapId(), foreign));
            assertThat(service.list(other.roadmapId())).hasSize(1);
        }

        @Test
        void doesNotDeleteARequiresBecauseItIsRemovedFromTheRules() {
            UUID edge = graph.addPrerequisite(roadmap.loops(), roadmap.variables()).id();

            assertApiError(HttpStatus.NOT_FOUND, "relation.not-found",
                    () -> service.delete(roadmap.roadmapId(), edge));
            assertThat(nodePrerequisites.findByNodeId(roadmap.loops())).hasSize(1);
        }

        @Test
        void rejectsAnUnknownRelation() {
            assertApiError(HttpStatus.NOT_FOUND, "relation.not-found",
                    () -> service.delete(roadmap.roadmapId(), UUID.randomUUID()));
        }

        @Test
        void rejectsChangesOnAnArchivedCourse() {
            UUID id = service.create(roadmap.roadmapId(),
                    relation(roadmap.variables(), roadmap.loops(), "related_to")).id();
            archive(roadmap.roadmapId());

            assertApiError(HttpStatus.CONFLICT, "course.archived", () -> service.delete(roadmap.roadmapId(), id));
        }
    }

    @Nested
    @DisplayName("hidden types")
    class HiddenTypes {

        @Test
        void startsWithEveryTypeVisible() {
            assertThat(service.hiddenTypes(roadmap.roadmapId()).hiddenTypes()).isEmpty();
        }

        @Test
        void hidesTheRequestedTypesInCatalogOrder() {
            service.replaceHiddenTypes(roadmap.roadmapId(), List.of("part_of", "requires", "belongs_to"));

            assertThat(service.hiddenTypes(roadmap.roadmapId()).hiddenTypes())
                    .containsExactly(RelationType.REQUIRES, RelationType.BELONGS_TO, RelationType.PART_OF);
        }

        @Test
        void showsAgainTheTypesLeftOutOfTheRequest() {
            service.replaceHiddenTypes(roadmap.roadmapId(), List.of("belongs_to", "related_to"));

            service.replaceHiddenTypes(roadmap.roadmapId(), List.of("related_to"));

            assertThat(service.hiddenTypes(roadmap.roadmapId()).hiddenTypes())
                    .containsExactly(RelationType.RELATED_TO);
        }

        @Test
        void hidesAgainATypeThatWasShown() {
            service.replaceHiddenTypes(roadmap.roadmapId(), List.of("recommends"));
            service.replaceHiddenTypes(roadmap.roadmapId(), List.of());

            service.replaceHiddenTypes(roadmap.roadmapId(), List.of("recommends"));

            assertThat(service.hiddenTypes(roadmap.roadmapId()).hiddenTypes())
                    .containsExactly(RelationType.RECOMMENDS);
        }

        @Test
        void collapsesRepeatedTypes() {
            service.replaceHiddenTypes(roadmap.roadmapId(), List.of("part_of", "part_of"));

            assertThat(service.hiddenTypes(roadmap.roadmapId()).hiddenTypes())
                    .containsExactly(RelationType.PART_OF);
        }

        @Test
        void rejectsATypeOutsideTheCatalogWithoutChangingAnything() {
            service.replaceHiddenTypes(roadmap.roadmapId(), List.of("belongs_to"));

            assertApiError(HttpStatus.BAD_REQUEST, "relation.type-unknown",
                    () -> service.replaceHiddenTypes(roadmap.roadmapId(), List.of("related_to", "is_a")));
            assertThat(service.hiddenTypes(roadmap.roadmapId()).hiddenTypes())
                    .containsExactly(RelationType.BELONGS_TO);
        }

        @Test
        void keepsEachRoadmapSeparate() {
            TwoUnits other = twoUnits(graph, roadmaps, UUID.randomUUID());

            service.replaceHiddenTypes(other.roadmapId(), List.of("related_to"));

            assertThat(service.hiddenTypes(roadmap.roadmapId()).hiddenTypes()).isEmpty();
        }

        @Test
        void rejectsChangesOnAnArchivedCourse() {
            archive(roadmap.roadmapId());

            assertApiError(HttpStatus.CONFLICT, "course.archived",
                    () -> service.replaceHiddenTypes(roadmap.roadmapId(), List.of("related_to")));
        }

        @Test
        void rejectsAnUnknownRoadmap() {
            assertApiError(HttpStatus.NOT_FOUND, "roadmap.not-found-by-id",
                    () -> service.hiddenTypes(UUID.randomUUID()));
        }
    }

    private void archive(UUID roadmapId) {
        RoadmapEntity entity = roadmaps.findById(roadmapId).orElseThrow();
        entity.setArchived(true);
        roadmaps.save(entity);
    }

    private static void assertApiError(HttpStatus status, String messageKey, Executable call) {
        ApiException error = assertThrows(ApiException.class, call);
        assertThat(error.getStatusCode()).isEqualTo(status);
        assertThat(error.getMessageKey()).isEqualTo(messageKey);
    }
}
