package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.BaseEntity;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.entities.ContentReadingEntity;
import com.utn.tpi.roadmap.entities.HiddenRelationTypeEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.NodeRelationEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.entities.SectionRelationEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.UnlockRuleGroupEntity;
import com.utn.tpi.roadmap.entities.UnlockRuleOperandEntity;
import com.utn.tpi.roadmap.models.Biome;
import com.utn.tpi.roadmap.models.IconKey;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.models.ResourceType;
import com.utn.tpi.roadmap.models.SectionSource;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.HiddenRelationTypeRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRelationRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.NodeUnlockRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionRelationRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.UnlockRuleGroupRepository;
import com.utn.tpi.roadmap.repositories.UnlockRuleOperandRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleNode;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-71.1 y T-71.2 (HU-71, DEC-017 G4/G8): clonar un roadmap con sus
 * restricciones. La copia es igual al original salvo los ids, ninguna regla
 * apunta al original y no arrastra progreso. Base real (Flyway en H2).
 */
@SpringBootTest
class RoadmapCloneTest {

    private static final String API = "/api/roadmap";

    private static final long SECTION_MIN_XP = 100L;

    private static final long GROUP_MIN_XP = 50L;

    private static final long XP = 250L;

    /** Ventana de disponibilidad de la fixture: abre antes de cerrar (V59). */
    private static final Instant AVAILABLE_FROM = Instant.parse("2026-01-10T10:00:00Z");

    /** Fin de la ventana de disponibilidad de la fixture (V59). */
    private static final Instant AVAILABLE_UNTIL = Instant.parse("2026-02-10T10:00:00Z");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private NodePrerequisiteRepository nodePrerequisites;

    @Autowired
    private SectionPrerequisiteRepository sectionPrerequisites;

    @Autowired
    private UnlockRuleGroupRepository ruleGroups;

    @Autowired
    private UnlockRuleOperandRepository ruleOperands;

    @Autowired
    private NodeRelationRepository nodeRelations;

    @Autowired
    private SectionRelationRepository sectionRelations;

    @Autowired
    private HiddenRelationTypeRepository hiddenTypes;

    /** Real; el caso de rollback lo hace fallar a mitad de copia. */
    @MockitoSpyBean
    private RuleTreeStore ruleTrees;

    /** {@link #professor} es dueño de los dos cursos; los demás, de uno solo. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private NodeUnlockRepository nodeUnlocks;

    @Autowired
    private ContentReadingRepository contentReadings;

    @Autowired
    private XpMovementRepository movements;

    private MockMvc mvc;

    private final UUID student = UUID.randomUUID();

    private final UUID course = UUID.randomUUID();

    private final UUID otherCourse = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID sourceOnlyOwner = UUID.randomUUID();

    private final UUID targetOnlyOwner = UUID.randomUUID();

    private RoadmapEntity original;

    private SectionEntity unit1;

    private SectionEntity unit2;

    private NodeEntity intro;

    private NodeEntity loops;

    private NodeEntity reading;

    private NodeEntity exam;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ownership.isOwner(professor, course)).thenReturn(true);
        when(ownership.isOwner(professor, otherCourse)).thenReturn(true);
        when(ownership.isOwner(sourceOnlyOwner, course)).thenReturn(true);
        when(ownership.isOwner(targetOnlyOwner, otherCourse)).thenReturn(true);
        RoadmapTestSupport.allowTestOrganization(ownership);
        buildOriginal();
    }

    @Test
    void clonesLayoutAndRemapsSectionAndPrerequisiteIds() throws Exception {
        String path = API + "/roadmaps/" + original.getId() + "/layout";
        String tag = mvc.perform(get(path).with(owner())).andExpect(status().isOk())
                .andReturn().getResponse().getHeader("ETag");
        String key = "REQUIRES:" + intro.getId() + "->" + loops.getId();
        String body = """
                {"regions":[{"regionId":"%s","offsetX":120,"offsetY":-40}],"edges":[{
                "key":"%s","kind":"REQUIRES","sourceType":"node","sourceId":"%s",
                "targetType":"node","targetId":"%s","relationId":null,"sourceSide":"right",
                "targetSide":"left","waypoints":[{"x":10,"y":0}],"start":{"x":0,"y":0},
                "end":{"x":10,"y":10},"basis":{"source":{"x":0,"y":0,"width":10,"height":10},
                "target":{"x":10,"y":10,"width":10,"height":10}}}]}
                """.formatted(unit1.getId(), key, intro.getId(), loops.getId());
        mvc.perform(put(path).with(owner()).header("If-Match", tag).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isOk());
        UUID clone = cloneOk(otherCourse, "Copia con layout");
        UUID sectionId = sectionsOf(clone).stream().filter(section -> "Unidad 1".equals(section.getName()))
                .findFirst().orElseThrow().getId();
        UUID source = nodeByName(clone, "Intro").getId();
        UUID target = nodeByName(clone, "Bucles").getId();
        mvc.perform(get(API + "/roadmaps/" + clone + "/layout").with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.regions[0].region_id").value(sectionId.toString()))
                .andExpect(jsonPath("$.edges[0].key").value("REQUIRES:" + source + "->" + target));
    }

    @Test
    void clonesLayoutAndRemapsTypedRelationId() throws Exception {
        NodeRelationEntity relation = nodeRelations.saveAndFlush(
                nodeRelation(intro, loops, RelationType.RECOMMENDS, "Repaso", true));
        String path = API + "/roadmaps/" + original.getId() + "/layout";
        String tag = mvc.perform(get(path).with(owner())).andExpect(status().isOk())
                .andReturn().getResponse().getHeader("ETag");
        String key = "RECOMMENDS:" + relation.getId();
        String body = """
                {"regions":[],"edges":[{
                "key":"%s","kind":"RECOMMENDS","source_type":"node","source_id":"%s",
                "target_type":"node","target_id":"%s","relation_id":"%s","source_side":"right",
                "target_side":"left","waypoints":[{"x":10,"y":0}],"start":{"x":0,"y":0},
                "end":{"x":10,"y":10},"basis":{"source":{"x":0,"y":0,"width":10,"height":10},
                "target":{"x":10,"y":10,"width":10,"height":10}}}]}
                """.formatted(key, intro.getId(), loops.getId(), relation.getId());
        mvc.perform(put(path).with(owner()).header("If-Match", tag).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isOk());
        UUID clone = cloneOk(otherCourse, "Copia con relacion tipada en layout");
        UUID source = nodeByName(clone, "Intro").getId();
        UUID target = nodeByName(clone, "Bucles").getId();
        List<NodeRelationEntity> copiedRelations = nodeRelations.findByRoadmapIdOrderByCreatedAtAsc(clone);
        assertThat(copiedRelations).hasSize(1);
        UUID copiedRelationId = copiedRelations.get(0).getId();
        assertThat(copiedRelationId).isNotEqualTo(relation.getId());

        mvc.perform(get(API + "/roadmaps/" + clone + "/layout").with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edges[0].key").value("RECOMMENDS:" + copiedRelationId))
                .andExpect(jsonPath("$.edges[0].relation_id").value(copiedRelationId.toString()))
                .andExpect(jsonPath("$.edges[0].source_id").value(source.toString()))
                .andExpect(jsonPath("$.edges[0].target_id").value(target.toString()));
    }

    @Test
    void copyRulesSupportsMixedElementTypesInRuleTree() throws Exception {
        RuleGroup mixedTree = RuleGroup.and(
                new RuleLeaf(intro.getId(), RuleElementType.NODE),
                new RuleLeaf(unit1.getId(), RuleElementType.SECTION)
        );
        ruleTrees.replace(exam.getId(), RuleOwnerType.NODE, course, mixedTree);

        UUID clone = cloneOk(otherCourse, "Copia con reglas mixtas");
        NodeEntity copiedExam = nodeByName(clone, "Examen");
        NodeEntity copiedIntro = nodeByName(clone, "Intro");
        SectionEntity copiedUnit1 = sectionsOf(clone).stream()
                .filter(s -> "Unidad 1".equals(s.getName())).findFirst().orElseThrow();

        RuleGroup copiedTree = ruleTrees.find(copiedExam.getId(), RuleOwnerType.NODE).orElseThrow();
        List<RuleLeaf> leaves = copiedTree.operands().stream()
                .map(op -> (RuleLeaf) op)
                .toList();

        assertThat(leaves).hasSize(2);
        assertThat(leaves).extracting(RuleLeaf::elementId)
                .containsExactlyInAnyOrder(copiedIntro.getId(), copiedUnit1.getId());
        assertThat(leaves).extracting(RuleLeaf::elementType)
                .containsExactlyInAnyOrder(RuleElementType.NODE, RuleElementType.SECTION);
    }

    /** CA: la copia es igual al original salvo los ids, con un árbol AND/OR de 3 niveles. */
    @Test
    void theCopyHasTheSameStructureExceptTheIds() throws Exception {
        allowMultiple(course);

        UUID copyId = cloneOk(course, "Programación – comisión B");

        assertThat(shapeOf(copyId)).isEqualTo(shapeOf(original.getId()));
        assertThat(nodeIdsOf(copyId)).doesNotContainAnyElementsOf(nodeIdsOf(original.getId()));
        assertThat(sectionIdsOf(copyId)).doesNotContainAnyElementsOf(sectionIdsOf(original.getId()));
        RuleGroup copied = ruleTrees.find(nodeByName(copyId, "Examen").getId(), RuleOwnerType.NODE).orElseThrow();
        assertThat(copied.depth()).isEqualTo(3);
        RoadmapEntity copy = roadmaps.findById(copyId).orElseThrow();
        assertThat(copy.getProgressScope()).isEqualTo(ProgressScope.ROADMAP);
        assertThat(copy.isPrimary()).isFalse();
    }

    /** Los overrides de IA del nodo (marca y asistentes) viajan con la copia. */
    @Test
    void theCopyKeepsTheNodeAiOverrides() throws Exception {
        allowMultiple(course);
        exam.setUsesAi(false);
        exam.setAiRoles("");
        nodes.saveAndFlush(exam);
        loops.setUsesAi(true);
        loops.setAiRoles("TUTOR");
        nodes.saveAndFlush(loops);
        // Un nodo sin marca (hereda) también viaja como heredado, no como apagado.
        intro.setUsesAi(null);
        intro.setAiRoles(null);
        nodes.saveAndFlush(intro);

        UUID copyId = cloneOk(course, "Programación – comisión IA");

        NodeEntity copiedExam = nodeByName(copyId, "Examen");
        assertThat(copiedExam.getUsesAi()).isFalse();
        assertThat(copiedExam.getAiRoles()).isEmpty();
        NodeEntity copiedLoops = nodeByName(copyId, "Bucles");
        assertThat(copiedLoops.getUsesAi()).isTrue();
        assertThat(copiedLoops.getAiRoles()).isEqualTo("TUTOR");
        NodeEntity copiedIntro = nodeByName(copyId, "Intro");
        assertThat(copiedIntro.getUsesAi()).isNull();
        assertThat(copiedIntro.getAiRoles()).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void theCopyPreservesInheritedEmptyAndExplicitItemEffects(boolean sameCourse) throws Exception {
        if (sameCourse) {
            allowMultiple(course);
        }
        intro.setAllowedItemEffects(null);
        loops.setAllowedItemEffects("");
        exam.setAllowedItemEffects("ABSORB_FAILURE,XP_MULTIPLIER");
        nodes.saveAllAndFlush(List.of(intro, loops, exam));

        UUID copyId = cloneOk(sameCourse ? course : otherCourse, "Copia con efectos");

        assertThat(nodeByName(copyId, "Intro").getAllowedItemEffects()).isNull();
        assertThat(nodeByName(copyId, "Bucles").getAllowedItemEffects()).isEmpty();
        assertThat(nodeByName(copyId, "Examen").getAllowedItemEffects())
                .isEqualTo("ABSORB_FAILURE,XP_MULTIPLIER");
        // Cambiar una restricción en la copia no debe cambiar la del original.
        NodeEntity copiedExam = nodeByName(copyId, "Examen");
        copiedExam.setAllowedItemEffects("");
        nodes.saveAndFlush(copiedExam);
        assertThat(nodes.findById(exam.getId()).orElseThrow().getAllowedItemEffects())
                .isEqualTo("ABSORB_FAILURE,XP_MULTIPLIER");
        // Tampoco debe heredar cambios posteriores del nodo de origen.
        loops.setAllowedItemEffects("COIN_MULTIPLIER");
        nodes.saveAndFlush(loops);
        assertThat(nodeByName(copyId, "Bucles").getAllowedItemEffects()).isEmpty();
    }

    /** CA: ninguna arista, grupo ni operando de la copia apunta a ids del original. */
    @Test
    void crossCourseCopyOfAContentWithoutMaterialIsUnavailable() throws Exception {
        NodeEntity orphan = node(unit1, "Lectura sin material", 9, NodeType.CONTENT, UUID.randomUUID());
        orphan.setResourceUrl(null);
        orphan.setResourceType(null);
        orphan.setAvailable(true);
        nodes.saveAndFlush(orphan);

        UUID copyId = cloneOk(otherCourse, "Copia sin material");

        NodeEntity copied = nodeByName(copyId, "Lectura sin material");
        assertThat(copied.getContentId()).isNull();
        assertThat(copied.isAvailable()).isFalse();
    }

    @Test
    void noRuleOfTheCopyPointsToTheOriginal() throws Exception {
        UUID copyId = cloneOk(otherCourse, "Programación");

        Set<UUID> originalIds = new HashSet<>(nodeIdsOf(original.getId()));
        originalIds.addAll(sectionIdsOf(original.getId()));
        Set<UUID> copyNodes = new HashSet<>(nodeIdsOf(copyId));
        Set<UUID> copySections = new HashSet<>(sectionIdsOf(copyId));

        List<NodePrerequisiteEntity> nodeEdges = nodePrerequisites.findByNodeIdIn(copyNodes);
        assertThat(nodeEdges).hasSize(4)
                .allSatisfy(edge -> assertThat(copyNodes).contains(edge.getPrerequisiteNodeId()));
        List<SectionPrerequisiteEntity> sectionEdges = sectionPrerequisites.findBySectionIdIn(copySections);
        assertThat(sectionEdges).hasSize(1)
                .allSatisfy(edge -> assertThat(copySections).contains(edge.getPrerequisiteSectionId()));

        List<UnlockRuleGroupEntity> groups = new ArrayList<>(
                ruleGroups.findByOwnerIdInAndOwnerType(copyNodes, RuleOwnerType.NODE));
        groups.addAll(ruleGroups.findByOwnerIdInAndOwnerType(copySections, RuleOwnerType.SECTION));
        Set<UUID> groupIds = groups.stream().map(BaseEntity::getId).collect(Collectors.toSet());
        assertThat(groups).hasSize(4).allSatisfy(group -> {
            assertThat(group.getCourseCohortId()).isEqualTo(otherCourse);
            assertThat(group.getParentGroupId() == null || groupIds.contains(group.getParentGroupId())).isTrue();
        });
        Set<UUID> copyIds = new HashSet<>(copyNodes);
        copyIds.addAll(copySections);
        List<UnlockRuleOperandEntity> operands = ruleOperands.findByGroupIdIn(groupIds);
        assertThat(operands).hasSize(4).allSatisfy(operand -> {
            assertThat(originalIds).doesNotContain(operand.getElementId());
            assertThat(copyIds).contains(operand.getElementId());
            assertThat(operand.getCourseCohortId()).isEqualTo(otherCourse);
        });
        assertThat(ruleGroups.findByOwnerIdInAndOwnerType(nodeIdsOf(original.getId()), RuleOwnerType.NODE))
                .hasSize(3);
    }

    /**
     * Relaciones con tipo (V38, T-65.5): la copia trae las de nodos y unidades
     * con tipo, etiqueta y visibilidad, apuntando a la copia, y los tipos ocultos.
     */
    @Test
    void theCopyKeepsTheTypedRelationsPointingToTheCopy() throws Exception {
        nodeRelations.saveAndFlush(nodeRelation(intro, loops, RelationType.RECOMMENDS, "Repaso", true));
        sectionRelations.saveAndFlush(sectionRelation(unit1, unit2, RelationType.RELATED_TO, null, false));
        HiddenRelationTypeEntity hidden = new HiddenRelationTypeEntity();
        hidden.setRoadmapId(original.getId());
        hidden.setRelationType(RelationType.PART_OF);
        hiddenTypes.saveAndFlush(hidden);

        UUID copyId = cloneOk(otherCourse, "Con relaciones");

        List<NodeRelationEntity> copiedNodes = nodeRelations.findByRoadmapIdOrderByCreatedAtAsc(copyId);
        assertThat(copiedNodes).singleElement().satisfies(relation -> {
            assertThat(relation.getSourceId()).isEqualTo(nodeByName(copyId, intro.getName()).getId());
            assertThat(relation.getTargetId()).isEqualTo(nodeByName(copyId, loops.getName()).getId());
            assertThat(relation.getRelationType()).isEqualTo(RelationType.RECOMMENDS);
            assertThat(relation.getLabel()).isEqualTo("Repaso");
            assertThat(relation.isVisible()).isTrue();
        });
        List<SectionRelationEntity> copiedSections = sectionRelations.findByRoadmapIdOrderByCreatedAtAsc(copyId);
        assertThat(copiedSections).singleElement().satisfies(relation -> {
            assertThat(sectionIdsOf(copyId)).contains(relation.getSourceId(), relation.getTargetId());
            assertThat(relation.getRelationType()).isEqualTo(RelationType.RELATED_TO);
            assertThat(relation.isVisible()).isFalse();
        });
        assertThat(hiddenTypes.findByRoadmapId(copyId)).extracting(HiddenRelationTypeEntity::getRelationType)
                .containsExactly(RelationType.PART_OF);
        assertThat(nodeRelations.findByRoadmapIdOrderByCreatedAtAsc(original.getId())).hasSize(1);
        assertThat(sectionRelations.findByRoadmapIdOrderByCreatedAtAsc(original.getId())).hasSize(1);
    }

    /** CA: alumnos avanzados en el original; la copia no trae completados, desbloqueos, lecturas ni XP. */
    @Test
    void theCopyHasNoProgress() throws Exception {
        enroll(course);
        progressService.recordResult(UUID.randomUUID(), new ChallengeResult(course, student,
                intro.getChallengeId(), XP, false, true, intro.getId(), null, null));
        assertThat(nodeUnlocks.existsByStudentIdAndNodeId(student, loops.getId())).isTrue();
        contentReadings.saveAndFlush(ContentReadingEntity.builder().studentId(student).nodeId(reading.getId())
                .build());
        allowMultiple(course);

        UUID copyId = cloneOk(course, "Copia sin progreso");

        assertThat(nodeIdsOf(copyId)).hasSize(4).allSatisfy(nodeId -> {
            assertThat(completedNodes.findStudentIdsByNodeId(nodeId)).isEmpty();
            assertThat(unlockedStudents(nodeId)).isEmpty();
            assertThat(contentReadings.countByStudentIdAndNodeId(student, nodeId)).isZero();
        });
        assertThat(movementsOf(copyId)).isZero();
        assertThat(completedNodes.existsByStudentIdAndNodeId(student, intro.getId())).isTrue();
        assertThat(movementsOf(original.getId())).isEqualTo(1);
    }

    /** CA (G8): el evento del Motor con un nodo de la copia suma en la copia, no en el original. */
    @Test
    void aMotorEventOnACopiedNodeIsRecordedInTheCopy() throws Exception {
        enroll(course);
        allowMultiple(course);
        UUID copyId = cloneOk(course, "Copia del Motor");
        NodeEntity copiedIntro = nodeByName(copyId, "Intro");

        progressService.recordResult(UUID.randomUUID(), new ChallengeResult(course, student,
                copiedIntro.getChallengeId(), XP, false, true, copiedIntro.getId(), null, null));

        assertThat(completedNodes.existsByStudentIdAndNodeId(student, copiedIntro.getId())).isTrue();
        assertThat(completedNodes.existsByStudentIdAndNodeId(student, intro.getId())).isFalse();
        assertThat(movementsOf(copyId)).isEqualTo(1);
        assertThat(movementsOf(original.getId())).isZero();
    }

    /** Decisión 2: en el mismo curso las anclas a Courses se copian tal cual y unlinked viene vacío. */
    @Test
    void inTheSameCourseTheAnchorsAreKept() throws Exception {
        allowMultiple(course);

        String body = cloneAs(owner(), original.getId(), course, "Mismo curso", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.course_id").value(course.toString()))
                .andExpect(jsonPath("$.data.unlinked.length()").value(0))
                .andReturn().getResponse().getContentAsString();
        UUID copyId = UUID.fromString(JsonPath.read(body, "$.data.roadmap_id"));

        assertThat(sectionsOf(copyId).get(0).getCourseSectionId()).isEqualTo(unit1.getCourseSectionId());
        assertThat(nodeByName(copyId, "Lectura").getContentId()).isEqualTo(reading.getContentId());
    }

    /** El clon conserva el origen propio de las unidades. */
    @Test
    void clonePreservesOwnSectionSource() throws Exception {
        allowMultiple(course);
        original.setSectionSource(SectionSource.OWN);
        roadmaps.saveAndFlush(original);

        String body = cloneAs(owner(), original.getId(), course, "Copia propia", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.section_source").value("OWN"))
                .andReturn().getResponse().getContentAsString();
        UUID copyId = UUID.fromString(JsonPath.read(body, "$.data.roadmap_id"));

        assertThat(roadmaps.findById(copyId).orElseThrow().getSectionSource()).isEqualTo(SectionSource.OWN);
    }

    /** El clon conserva también el origen sincronizado por Courses. */
    @Test
    void clonePreservesCourseSectionSource() throws Exception {
        allowMultiple(course);
        original.setSectionSource(SectionSource.COURSE);
        roadmaps.saveAndFlush(original);

        String body = cloneAs(owner(), original.getId(), course, "Copia Courses", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.section_source").value("COURSE"))
                .andReturn().getResponse().getContentAsString();
        UUID copyId = UUID.fromString(JsonPath.read(body, "$.data.roadmap_id"));

        assertThat(roadmaps.findById(copyId).orElseThrow().getSectionSource()).isEqualTo(SectionSource.COURSE);
    }

    /**
     * Decisión 2 y 4: a otro curso sin roadmaps, la copia queda principal, hereda
     * el modo de XP y lista en unlinked lo que perdió el ancla a Courses.
     */
    @Test
    void inAnotherCourseTheAnchorsAreDroppedAndListed() throws Exception {
        String body = cloneAs(owner(), original.getId(), otherCourse, "Otro curso", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.course_id").value(otherCourse.toString()))
                .andExpect(jsonPath("$.data.name").value("Otro curso"))
                .andExpect(jsonPath("$.data.is_primary").value(true))
                .andExpect(jsonPath("$.data.progress_scope").value("ROADMAP"))
                .andExpect(jsonPath("$.data.unlinked.length()").value(2))
                .andReturn().getResponse().getContentAsString();
        UUID copyId = UUID.fromString(JsonPath.read(body, "$.data.roadmap_id"));
        SectionEntity copiedUnit = sectionsOf(copyId).get(0);
        NodeEntity copiedReading = nodeByName(copyId, "Lectura");

        assertThat(copiedUnit.getCourseSectionId()).isNull();
        assertThat(copiedReading.getContentId()).isNull();
        assertThat(sectionsOf(copyId).get(1).getCourseSectionId()).isNull();
        assertThat(JsonPath.<List<String>>read(body, "$.data.unlinked[*].id"))
                .containsExactly(copiedUnit.getId().toString(), copiedReading.getId().toString());
        assertThat(JsonPath.<List<String>>read(body, "$.data.unlinked[*].type")).containsExactly("SECTION", "NODE");
        assertThat(JsonPath.<List<String>>read(body, "$.data.unlinked[*].name"))
                .containsExactly("Unidad 1", "Lectura");
    }

    /** CA: 403 al profesor dueño de uno solo de los dos cursos (y al alumno), sin crear nada. */
    @Test
    void onlyTheOwnerOfBothCoursesClones() throws Exception {
        for (RequestPostProcessor denied : new RequestPostProcessor[] {
            actingAs(Roles.COURSE_PROFESSOR, sourceOnlyOwner), actingAs(Roles.COURSE_PROFESSOR, targetOnlyOwner),
            actingAs(Roles.STUDENT, professor)}) {
            cloneAs(denied, original.getId(), otherCourse, "Sin permiso", null).andExpect(status().isForbidden());
        }
        cloneAs(actingAs(Roles.COURSE_PROFESSOR, sourceOnlyOwner), original.getId(), otherCourse, "x", null)
                .andExpect(jsonPath("$.code").value("ROADMAP_COURSE_NOT_OWNER"))
                .andExpect(jsonPath("$.params.courseCohortId").value(otherCourse.toString()));
        assertThat(roadmaps.findAllByCourseCohortId(otherCourse)).isEmpty();

        UUID freshCourse = UUID.randomUUID();
        cloneAs(actingAs(Roles.GESTOR, UUID.randomUUID()), original.getId(), freshCourse, "Gestor", null)
                .andExpect(status().isCreated());
    }

    /** CA: 409 nombre repetido o varios roadmaps apagado; 404 origen inexistente; 400 con target_group_id. */
    @Test
    void theRulesOfT57ApplyToTheTarget() throws Exception {
        cloneAs(owner(), original.getId(), course, "Copia", null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_MULTIPLE_NOT_ALLOWED"));
        allowMultiple(course);
        cloneAs(owner(), original.getId(), course, "  ROADMAP PRINCIPAL ", null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_NAME_TAKEN"));
        cloneAs(owner(), UUID.randomUUID(), course, "Copia", null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROADMAP_NOT_FOUND_BY_ID"));
        cloneAs(owner(), original.getId(), course, "Copia", UUID.randomUUID())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_CLONE_GROUP_UNSUPPORTED"));
        cloneAs(owner(), original.getId(), null, "Copia", null).andExpect(status().isBadRequest());
        cloneAs(owner(), original.getId(), course, "  ", null).andExpect(status().isBadRequest());

        assertThat(roadmaps.findAllByCourseCohortId(course)).hasSize(1);
    }

    /** CA: si la copia falla a mitad (reglas de unidad), rollback: no queda roadmap, unidad, nodo ni regla. */
    @Test
    void aFailureHalfwayRollsEverythingBack() throws Exception {
        long sectionCount = sections.count();
        long nodeCount = nodes.count();
        long edgeCount = nodePrerequisites.count();
        long groupCount = ruleGroups.count();
        doThrow(new IllegalStateException("falla a mitad de copia"))
                .when(ruleTrees).findAll(anyCollection(), eq(RuleOwnerType.SECTION));

        cloneAs(owner(), original.getId(), otherCourse, "A medias", null)
                .andExpect(status().isInternalServerError());

        assertThat(roadmaps.findAllByCourseCohortId(otherCourse)).isEmpty();
        assertThat(sections.count()).isEqualTo(sectionCount);
        assertThat(nodes.count()).isEqualTo(nodeCount);
        assertThat(nodePrerequisites.count()).isEqualTo(edgeCount);
        assertThat(ruleGroups.count()).isEqualTo(groupCount);
    }

    // ---- fixture ----

    /** T-58.2: las zonas se copian dentro de la copia de su padre, con sus nodos y sus reglas. */
    @Test
    void theCopyKeepsEachSubsectionInsideTheCopyOfItsParent() throws Exception {
        SectionEntity zoneA = zone("Zona A", 1, unit2);
        SectionEntity zoneB = zone("Zona B", 2, unit2);
        node(zoneA, "Desafío de la zona", 1, NodeType.PRACTICAL_CHALLENGE, null);
        SectionPrerequisiteEntity zoneEdge = new SectionPrerequisiteEntity();
        zoneEdge.setSectionId(zoneB.getId());
        zoneEdge.setPrerequisiteSectionId(unit1.getId());
        sectionPrerequisites.saveAndFlush(zoneEdge);
        ruleTrees.replace(zoneB.getId(), RuleOwnerType.SECTION, course,
                new RuleGroup(PrerequisiteMode.AND, GROUP_MIN_XP,
                        List.of(RuleGroup.leaf(zoneA.getId()), RuleGroup.leaf(unit1.getId()))));

        UUID copyId = cloneOk(otherCourse, "Programación con zonas");

        Map<String, SectionEntity> copied = sectionsOf(copyId).stream()
                .collect(Collectors.toMap(SectionEntity::getName, Function.identity()));
        UUID copiedParent = copied.get("Unidad 2").getId();
        assertThat(copied.get("Zona A").parentSectionId()).isEqualTo(copiedParent);
        assertThat(copied.get("Zona B").parentSectionId()).isEqualTo(copiedParent);
        assertThat(copied.get("Unidad 1").isSubsection()).isFalse();
        assertThat(copied.get("Zona A").getSortOrder()).isEqualTo(1);
        assertThat(copied.get("Zona B").getSortOrder()).isEqualTo(2);
        assertThat(nodes.findBySectionOrderBySortOrderAsc(copied.get("Zona A")))
                .extracting(NodeEntity::getName).containsExactly("Desafío de la zona");
        assertThat(sectionPrerequisites.findBySectionId(copied.get("Zona B").getId()))
                .extracting(SectionPrerequisiteEntity::getPrerequisiteSectionId)
                .containsExactly(copied.get("Unidad 1").getId());
        assertThat(ruleTrees.find(copied.get("Zona B").getId(), RuleOwnerType.SECTION).orElseThrow().leaves())
                .containsExactlyInAnyOrder(copied.get("Zona A").getId(), copied.get("Unidad 1").getId());
    }

    /** HU-58: una zona dentro de otra zona se copia dentro de la copia de su zona. */
    @Test
    void theCopyKeepsAZoneInsideTheCopyOfItsZone() throws Exception {
        SectionEntity zone = zone("Zona A", 1, unit2);
        SectionEntity inner = zone("Claro", 1, zone);
        node(inner, "Desafío del claro", 1, NodeType.PRACTICAL_CHALLENGE, null);

        UUID copyId = cloneOk(otherCourse, "Programación con zonas anidadas");

        Map<String, SectionEntity> copied = sectionsOf(copyId).stream()
                .collect(Collectors.toMap(SectionEntity::getName, Function.identity()));
        assertThat(copied.get("Zona A").parentSectionId()).isEqualTo(copied.get("Unidad 2").getId());
        assertThat(copied.get("Claro").parentSectionId()).isEqualTo(copied.get("Zona A").getId());
        assertThat(nodes.findBySectionOrderBySortOrderAsc(copied.get("Claro")))
                .extracting(NodeEntity::getName).containsExactly("Desafío del claro");
    }

    /** T-58.2: con zonas, la copia sigue siendo igual al original salvo los ids. */
    @Test
    void aRoadmapWithSubsectionsIsCopiedWithTheSameShape() throws Exception {
        SectionEntity zone = zone("Zona A", 1, unit1);
        node(zone, "Lectura de la zona", 1, NodeType.CONTENT, UUID.randomUUID());
        zone("Zona B", 1, unit2);
        allowMultiple(course);

        UUID copyId = cloneOk(course, "Programación – comisión C");

        assertThat(shapeOf(copyId)).isEqualTo(shapeOf(original.getId()));
        assertThat(sectionIdsOf(copyId)).hasSize(4).doesNotContainAnyElementsOf(sectionIdsOf(original.getId()));
        assertThat(sectionsOf(copyId).stream().filter(SectionEntity::isSubsection).map(SectionEntity::parentSectionId))
                .doesNotContainAnyElementsOf(sectionIdsOf(original.getId()));
    }

    /** T-58.2: el roadmap copiado responde las zonas anidadas, igual que el original. */
    @Test
    void theCopiedRoadmapAnswersTheSubsectionsNested() throws Exception {
        zone("Zona A", 1, unit2);

        UUID copyId = cloneOk(otherCourse, "Programación anidada");

        mvc.perform(get(API + "/roadmaps/" + copyId).with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections.length()").value(2))
                .andExpect(jsonPath("$.data.sections[1].name").value("Unidad 2"))
                .andExpect(jsonPath("$.data.sections[1].subsections[0].name").value("Zona A"));
    }

    /** T-58.2: una zona dada de baja no se copia. */
    @Test
    void aRemovedSubsectionIsNotCopied() throws Exception {
        SectionEntity gone = zone("Zona vieja", 1, unit2);
        gone.softDelete();
        sections.saveAndFlush(gone);

        UUID copyId = cloneOk(otherCourse, "Programación sin la zona vieja");

        assertThat(sectionsOf(copyId)).extracting(SectionEntity::getName)
                .containsExactlyInAnyOrder("Unidad 1", "Unidad 2");
    }

    private void enroll(UUID courseId) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(student);
        state.setActive(true);
        state.setLives(3);
        studentCourses.saveAndFlush(state);
    }

    private long movementsOf(UUID roadmapId) {
        return movements.findByStudentIdAndCourseCohortId(student, course, Pageable.unpaged()).stream()
                .filter(movement -> roadmapId.equals(movement.getRoadmapId()))
                .count();
    }

    /**
     * Curso con 2 unidades y 4 nodos vigentes + 1 dado de baja. Examen exige
     * Intro y (Bucles o (Lectura con 50 XP)); la unidad 2 exige la 1 con 100 XP.
     */
    private void buildOriginal() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(course);
        roadmap.setPrimary(true);
        roadmap.setProgressScope(ProgressScope.ROADMAP);
        original = roadmaps.saveAndFlush(roadmap);
        unit1 = section("Unidad 1", 1, UUID.randomUUID(), Biome.DESERT, PrerequisiteMode.AND);
        unit1.setVisible(false);
        unit1 = sections.saveAndFlush(unit1);
        unit2 = section("Unidad 2", 2, null, Biome.SNOW, PrerequisiteMode.OR);
        intro = node(unit1, "Intro", 1, NodeType.THEORETICAL_CHALLENGE, null);
        loops = node(unit1, "Bucles", 2, NodeType.PRACTICAL_CHALLENGE, null);
        reading = node(unit2, "Lectura", 1, NodeType.CONTENT, UUID.randomUUID());
        exam = node(unit2, "Examen", 2, NodeType.EXAM, null);
        NodeEntity gone = node(unit2, "Borrado", 3, NodeType.PRACTICAL_CHALLENGE, null);
        gone.softDelete();
        nodes.saveAndFlush(gone);

        nodeEdge(loops, intro);
        nodeEdge(exam, intro);
        nodeEdge(exam, loops);
        nodeEdge(exam, reading);
        SectionPrerequisiteEntity unitEdge = new SectionPrerequisiteEntity();
        unitEdge.setSectionId(unit2.getId());
        unitEdge.setPrerequisiteSectionId(unit1.getId());
        sectionPrerequisites.saveAndFlush(unitEdge);
        ruleTrees.replace(exam.getId(), RuleOwnerType.NODE, course, RuleGroup.and(
                RuleGroup.leaf(intro.getId()),
                RuleGroup.or(RuleGroup.leaf(loops.getId()),
                        new RuleGroup(PrerequisiteMode.AND, GROUP_MIN_XP, List.of(RuleGroup.leaf(reading.getId()))))));
        ruleTrees.replace(unit2.getId(), RuleOwnerType.SECTION, course,
                new RuleGroup(PrerequisiteMode.AND, SECTION_MIN_XP, List.of(RuleGroup.leaf(unit1.getId()))));
    }

    private SectionEntity section(String name, int order, UUID anchor, Biome biome, PrerequisiteMode mode) {
        SectionEntity section = new SectionEntity();
        section.setRoadmap(original);
        section.setName(name);
        section.setSortOrder(order);
        section.setCourseSectionId(anchor);
        section.setBiome(biome);
        section.setPrerequisiteMode(mode);
        section.setAvailableFrom(AVAILABLE_FROM);
        section.setAvailableUntil(AVAILABLE_UNTIL);
        return sections.saveAndFlush(section);
    }

    // El padre se fija en el alta (parent_section_id no es actualizable): se arma
    // la zona entera antes de guardarla.
    private SectionEntity zone(String name, int order, SectionEntity parent) {
        SectionEntity zone = new SectionEntity();
        zone.setRoadmap(original);
        zone.setParentSection(parent);
        zone.setName(name);
        zone.setSortOrder(order);
        zone.setPrerequisiteMode(PrerequisiteMode.AND);
        return sections.saveAndFlush(zone);
    }

    private NodeEntity node(SectionEntity section, String name, int order, NodeType type, UUID contentId) {
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setName(name);
        node.setSortOrder(order);
        node.setType(type);
        node.setContentId(contentId);
        node.setChallengeId(contentId == null ? UUID.randomUUID() : null);
        node.setMandatory(order % 2 == 1);
        node.setLivesPolicy(order == 2 ? LivesPolicy.RECOVERY : LivesPolicy.STANDARD);
        node.setPrerequisiteMode(order == 2 ? PrerequisiteMode.OR : PrerequisiteMode.AND);
        node.setAvailable(order != 2);
        node.setChallengeUnavailable(order == 2);
        node.setChallengePublished(order != 3);
        node.setIconKey(IconKey.GENERIC_GEM);
        node.setDescription("Descripción de " + name);
        node.setDifficulty("hard");
        node.setResourceUrl("https://example.com/" + order);
        node.setResourceType(ResourceType.VIDEO);
        node.setPositionX(order * 10);
        node.setPositionY(order * 20);
        node.setBiome("lava-" + order);
        node.setAvailableFrom(AVAILABLE_FROM);
        node.setAvailableUntil(AVAILABLE_UNTIL);
        node.setAllowedRetries(order * 10);
        node.setAllowedRetries(order);
        node.setTimeLimitMinutes(order * 5);
        return nodes.saveAndFlush(node);
    }

    private void nodeEdge(NodeEntity node, NodeEntity prerequisite) {
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(node.getId());
        edge.setPrerequisiteNodeId(prerequisite.getId());
        nodePrerequisites.saveAndFlush(edge);
    }

    // ---- lectura de la estructura sin ids ----

    /**
     * Estructura sin ids: unidades y nodos en orden con todas sus columnas,
     * aristas y árboles de reglas, todo nombrado por nombre.
     */
    private List<String> shapeOf(UUID roadmapId) {
        List<SectionEntity> units = sectionsOf(roadmapId);
        List<NodeEntity> all = units.stream().flatMap(u -> nodes.findBySectionOrderBySortOrderAsc(u).stream()).toList();
        Map<UUID, String> names = units.stream().collect(Collectors.toMap(BaseEntity::getId, SectionEntity::getName));
        all.forEach(n -> names.put(n.getId(), n.getName()));
        List<String> shape = new ArrayList<>();
        units.forEach(u -> shape.add(String.join("|", "S", u.getName(), "" + u.getSortOrder(), "" + u.getBiome(),
                "" + u.getPrerequisiteMode(), "" + u.getCourseSectionId(), "" + u.isVisible(),
                "" + u.getAvailableFrom(), "" + u.getAvailableUntil(), "" + names.get(u.parentSectionId()))));
        all.forEach(n -> shape.add(String.join("|", "N", names.get(n.getSection().getId()), n.getName(),
                "" + n.getSortOrder(), "" + n.getType(), "" + n.getChallengeId(), "" + n.isMandatory(),
                "" + n.getLivesPolicy(), "" + n.getPrerequisiteMode(), "" + n.isAvailable(),
                "" + n.isChallengeUnavailable(), "" + n.isChallengePublished(), "" + n.getContentId(), "" + n.getIconKey(), n.getDescription(),
                "" + n.getDifficulty(), n.getResourceUrl(), "" + n.getResourceType(), "" + n.getPositionX(),
                "" + n.getPositionY(), n.getBiome(), "" + n.getAvailableFrom(), "" + n.getAvailableUntil(),
                "" + n.getAllowedRetries(), "" + n.getTimeLimitMinutes())));
        nodePrerequisites.findByNodeIdIn(names.keySet()).stream()
                .map(e -> "NE|" + names.get(e.getNodeId()) + "->" + names.get(e.getPrerequisiteNodeId()))
                .sorted().forEach(shape::add);
        sectionPrerequisites.findBySectionIdIn(names.keySet()).stream()
                .map(e -> "SE|" + names.get(e.getSectionId()) + "->" + names.get(e.getPrerequisiteSectionId()))
                .sorted().forEach(shape::add);
        for (RuleOwnerType type : RuleOwnerType.values()) {
            ruleTrees.findAll(names.keySet(), type).entrySet().stream()
                    .map(t -> "R|" + type + "|" + names.get(t.getKey()) + "|" + render(t.getValue(), names::get))
                    .sorted().forEach(shape::add);
        }
        return shape;
    }

    private static String render(RuleNode node, Function<UUID, String> name) {
        if (node instanceof RuleLeaf leaf) {
            return name.apply(leaf.elementId());
        }
        RuleGroup group = (RuleGroup) node;
        return group.op() + "(" + group.minXp() + ")" + group.operands().stream()
                .map(operand -> render(operand, name)).collect(Collectors.joining(",", "[", "]"));
    }

    private List<SectionEntity> sectionsOf(UUID roadmapId) {
        return sections.findByRoadmapOrderBySortOrderAsc(roadmaps.findById(roadmapId).orElseThrow());
    }

    private List<UUID> sectionIdsOf(UUID roadmapId) {
        return sectionsOf(roadmapId).stream().map(BaseEntity::getId).toList();
    }

    private List<UUID> nodeIdsOf(UUID roadmapId) {
        return sectionsOf(roadmapId).stream()
                .flatMap(u -> nodes.findBySectionOrderBySortOrderAsc(u).stream())
                .map(BaseEntity::getId).toList();
    }

    private NodeEntity nodeByName(UUID roadmapId, String name) {
        return sectionsOf(roadmapId).stream()
                .flatMap(u -> nodes.findBySectionOrderBySortOrderAsc(u).stream())
                .filter(n -> name.equals(n.getName())).findFirst().orElseThrow();
    }

    // ---- HTTP ----

    private NodeRelationEntity nodeRelation(NodeEntity from, NodeEntity to, RelationType type, String label,
                                            boolean visible) {
        NodeRelationEntity relation = new NodeRelationEntity();
        relation.setRoadmapId(original.getId());
        relation.setSourceId(from.getId());
        relation.setTargetId(to.getId());
        relation.setRelationType(type);
        relation.setLabel(label);
        relation.setVisible(visible);
        return relation;
    }

    private SectionRelationEntity sectionRelation(SectionEntity from, SectionEntity to, RelationType type,
                                                  String label, boolean visible) {
        SectionRelationEntity relation = new SectionRelationEntity();
        relation.setRoadmapId(original.getId());
        relation.setSourceId(from.getId());
        relation.setTargetId(to.getId());
        relation.setRelationType(type);
        relation.setLabel(label);
        relation.setVisible(visible);
        return relation;
    }

    private UUID cloneOk(UUID targetCourse, String name) throws Exception {
        String body = cloneAs(owner(), original.getId(), targetCourse, name, null)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.data.roadmap_id"));
    }

    private ResultActions cloneAs(RequestPostProcessor actor, UUID roadmapId, UUID targetCourse, String name,
                                  UUID groupId) throws Exception {
        String json = "{\"target_course_id\":" + quoted(targetCourse) + ",\"name\":" + quoted(name)
                + (groupId == null ? "" : ",\"target_group_id\":\"" + groupId + "\"") + "}";
        return mvc.perform(post(API + "/roadmaps/" + roadmapId + "/clone")
                .contentType(MediaType.APPLICATION_JSON).content(json).with(actor));
    }

    private void allowMultiple(UUID courseId) throws Exception {
        mvc.perform(put(API + "/courses/" + courseId + "/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"multiple_roadmaps_allowed\":true}").with(owner())).andExpect(status().isOk());
    }

    private static String quoted(Object value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private RequestPostProcessor owner() {
        return actingAs(Roles.COURSE_PROFESSOR, professor);
    }

    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return RoadmapTestSupport.actingAs(role, userId);
    }

    private List<UUID> unlockedStudents(UUID nodeId) {
        return nodeUnlocks.findAll().stream()
                .filter(unlock -> nodeId.equals(unlock.getNodeId()))
                .map(unlock -> unlock.getStudentId())
                .toList();
    }
}
