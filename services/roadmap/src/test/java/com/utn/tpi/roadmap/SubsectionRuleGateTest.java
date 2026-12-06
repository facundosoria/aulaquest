package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.NodeBlockReason;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GateEvaluator;
import com.utn.tpi.roadmap.services.GateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.util.Optional;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-58.2 (HU-58 CA6, fase 2): una subsección exigida en el gate, de punta a
 * punta. La regla se guarda por el editor y el gate decide con el evaluador
 * real: una zona exigida abre cuando el alumno supera sus obligatorios, sola,
 * en un grupo o junto con el XP mínimo (T-58.1). Contra H2.
 */
@SpringBootTest
@DisplayName("Subsecciones exigidas en el gate")
class SubsectionRuleGateTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GateService gate;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private GateEvaluator evaluator;

    @Autowired
    private PlatformTransactionManager transactions;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private InventoryClient inventory;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(ownership.isInOrganization(any(UUID.class), eq(TestOrganization.ID))).thenReturn(true);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenAnswer(call -> Optional.of(
                new MotorChallengeDetail(call.getArgument(0), "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(call -> new StudentLives(call.getArgument(0), call.getArgument(1), 2, 0));
    }

    @Nested
    @DisplayName("una zona exigida sola")
    class ZoneAlone {

        @Test
        void theRequiredZoneBlocksUntilItsMandatoryNodesArePassed() throws Exception {
            String first = newSection("Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            String zoneNodeA = createNode(zone, true);
            String zoneNodeB = createNode(zone, true);
            String second = newSection("Unidad 2", 2);
            String target = createNode(second, true);
            flat(second, "AND", zone);
            UUID student = enroll(0);

            assertBlocked(student, target, GateReason.UNIT_PREREQUISITE_PENDING);

            pass(student, zoneNodeA);
            assertBlocked(student, target, GateReason.UNIT_PREREQUISITE_PENDING);

            pass(student, zoneNodeB);
            assertEligible(student, target);
        }

        @Test
        void theZoneOpensWithoutTheRestOfItsUnit() throws Exception {
            String first = newSection("Unidad 1", 1);
            createNode(first, true);
            String sister = newSubsection("1.1", 1, first);
            createNode(sister, true);
            String zone = newSubsection("1.2", 2, first);
            String zoneNode = createNode(zone, true);
            String second = newSection("Unidad 2", 2);
            String target = createNode(second, true);
            flat(second, "AND", zone);
            UUID student = enroll(0);

            pass(student, zoneNode);

            assertEligible(student, target);
        }

        @Test
        void passingASisterZoneDoesNotOpenIt() throws Exception {
            String first = newSection("Unidad 1", 1);
            String sister = newSubsection("1.1", 1, first);
            String sisterNode = createNode(sister, true);
            String zone = newSubsection("1.2", 2, first);
            createNode(zone, true);
            String second = newSection("Unidad 2", 2);
            String target = createNode(second, true);
            flat(second, "AND", zone);
            UUID student = enroll(0);

            pass(student, sisterNode);

            assertBlocked(student, target, GateReason.UNIT_PREREQUISITE_PENDING);
        }

        @Test
        void anOptionalNodeOfTheZoneIsNotNeeded() throws Exception {
            String first = newSection("Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            String mandatory = createNode(zone, true);
            createNode(zone, false);
            String second = newSection("Unidad 2", 2);
            String target = createNode(second, true);
            flat(second, "AND", zone);
            UUID student = enroll(0);

            pass(student, mandatory);

            assertEligible(student, target);
        }

        @Test
        void aZoneOfAnotherUnitBlocksOnlyTheZoneThatRequiresIt() throws Exception {
            String first = newSection("Unidad 1", 1);
            String required = newSubsection("1.2", 2, first);
            String requiredNode = createNode(required, true);
            String second = newSection("Unidad 2", 2);
            String parentNode = createNode(second, true);
            String zone = newSubsection("2.1", 1, second);
            String target = createNode(zone, true);
            flat(zone, "AND", required);
            UUID student = enroll(0);

            assertEligible(student, parentNode);
            assertBlocked(student, target, GateReason.UNIT_PREREQUISITE_PENDING);

            pass(student, requiredNode);
            assertEligible(student, target);
        }

        @Test
        void aSisterRequiredByAZoneOpensItWhenPassed() throws Exception {
            String unit = newSection("Unidad 1", 1);
            String zoneA = newSubsection("1.1", 1, unit);
            String nodeA = createNode(zoneA, true);
            String zoneB = newSubsection("1.2", 2, unit);
            String nodeB = createNode(zoneB, true);
            flat(zoneB, "AND", zoneA);
            UUID student = enroll(0);

            assertEligible(student, nodeA);
            assertBlocked(student, nodeB, GateReason.UNIT_PREREQUISITE_PENDING);

            pass(student, nodeA);
            assertEligible(student, nodeB);
        }

        @Test
        void eitherOfTwoZonesOpensAnOrRule() throws Exception {
            String first = newSection("Unidad 1", 1);
            String zoneA = newSubsection("1.1", 1, first);
            createNode(zoneA, true);
            String second = newSection("Unidad 2", 2);
            String zoneB = newSubsection("2.1", 1, second);
            String nodeB = createNode(zoneB, true);
            String third = newSection("Unidad 3", 3);
            String target = createNode(third, true);
            flat(third, "OR", zoneA, zoneB);
            UUID student = enroll(0);

            assertBlocked(student, target, GateReason.UNIT_PREREQUISITE_PENDING);

            pass(student, nodeB);
            assertEligible(student, target);
        }

        @Test
        void aStudentAlreadyInsideStaysInsideWhenAZoneIsRequiredLater() throws Exception {
            String first = newSection("Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            createNode(zone, true);
            String second = newSection("Unidad 2", 2);
            String passed = createNode(second, true);
            String pending = createNode(second, true);
            UUID student = enroll(0);
            pass(student, passed);

            flat(second, "AND", zone);

            assertEligible(student, pending);
        }
    }

    @Nested
    @DisplayName("una zona exigida con XP mínimo")
    class ZoneWithXp {

        @Test
        void theZoneAndTheXpAreBothNeeded() throws Exception {
            String first = newSection("Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            String zoneNode = createNode(zone, true);
            String second = newSection("Unidad 2", 2);
            String target = createNode(second, true);
            rule(second, "{\"op\":\"AND\",\"min_xp\":100,\"operands\":[" + leaf(zone) + "]}");

            UUID onlyZone = enroll(99);
            pass(onlyZone, zoneNode);
            UUID onlyXp = enroll(100);
            UUID both = enroll(100);
            pass(both, zoneNode);

            assertBlocked(onlyZone, target, GateReason.UNIT_PREREQUISITE_PENDING);
            assertBlocked(onlyXp, target, GateReason.UNIT_PREREQUISITE_PENDING);
            assertEligible(both, target);
        }

        @Test
        void theXpCanReplaceTheZoneInAnOrRule() throws Exception {
            String first = newSection("Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            String zoneNode = createNode(zone, true);
            String second = newSection("Unidad 2", 2);
            String target = createNode(second, true);
            rule(second, "{\"op\":\"OR\",\"operands\":[" + leaf(zone)
                    + ",{\"op\":\"AND\",\"min_xp\":300,\"operands\":[]}]}");

            UUID nothing = enroll(299);
            UUID byXp = enroll(300);
            UUID byZone = enroll(0);
            pass(byZone, zoneNode);

            assertBlocked(nothing, target, GateReason.UNIT_PREREQUISITE_PENDING);
            assertEligible(byXp, target);
            assertEligible(byZone, target);
        }

        @Test
        void aZoneRuleWithXpNeedsTheParentOpenToo() throws Exception {
            String first = newSection("Unidad 1", 1);
            String firstNode = createNode(first, true);
            String other = newSection("Unidad 0", 2);
            String otherZone = newSubsection("0.1", 1, other);
            String otherNode = createNode(otherZone, true);
            String second = newSection("Unidad 2", 3);
            String zone = newSubsection("2.1", 1, second);
            String target = createNode(zone, true);
            flat(second, "AND", first);
            rule(zone, "{\"op\":\"AND\",\"min_xp\":50,\"operands\":[" + leaf(otherZone) + "]}");

            UUID closedParent = enroll(50);
            pass(closedParent, otherNode);
            UUID lowXp = enroll(49);
            pass(lowXp, firstNode);
            pass(lowXp, otherNode);
            UUID everything = enroll(50);
            pass(everything, firstNode);
            pass(everything, otherNode);

            assertBlocked(closedParent, target, GateReason.UNIT_PREREQUISITE_PENDING);
            assertBlocked(lowXp, target, GateReason.UNIT_PREREQUISITE_PENDING);
            assertEligible(everything, target);
        }

        @Test
        void aNestedGroupWithZonesAndXpOpensWhenEitherBranchIsMet() throws Exception {
            String first = newSection("Unidad 1", 1);
            String zoneA = newSubsection("1.1", 1, first);
            String nodeA = createNode(zoneA, true);
            String zoneB = newSubsection("1.2", 2, first);
            String nodeB = createNode(zoneB, true);
            String second = newSection("Unidad 2", 2);
            String target = createNode(second, true);
            rule(second, "{\"op\":\"AND\",\"operands\":[" + leaf(zoneA) + ",{\"op\":\"OR\",\"operands\":["
                    + leaf(zoneB) + ",{\"op\":\"AND\",\"min_xp\":200,\"operands\":[]}]}]}");

            UUID onlyA = enroll(0);
            pass(onlyA, nodeA);
            UUID aAndXp = enroll(200);
            pass(aAndXp, nodeA);
            UUID aAndB = enroll(0);
            pass(aAndB, nodeA);
            pass(aAndB, nodeB);
            UUID xpWithoutA = enroll(500);
            pass(xpWithoutA, nodeB);

            assertBlocked(onlyA, target, GateReason.UNIT_PREREQUISITE_PENDING);
            assertEligible(aAndXp, target);
            assertEligible(aAndB, target);
            assertBlocked(xpWithoutA, target, GateReason.UNIT_PREREQUISITE_PENDING);
        }
    }

    @Nested
    @DisplayName("entrada puntual a otra unidad")
    class CrossUnitNodeEntry {

        @Test
        void aPassedCrossUnitLeafBypassesTheUnitRuleOnlyForItsNode() throws Exception {
            String prerequisiteUnit = newSection("Prerequisito", 1);
            String prerequisite = createNode(prerequisiteUnit, true);
            createNode(prerequisiteUnit, true);
            String targetUnit = newSection("Bloqueada", 2);
            String target = createNode(targetUnit, true);
            String sibling = createNode(targetUnit, true);
            flat(targetUnit, "AND", prerequisiteUnit);
            nodeRule(target, "{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + prerequisite + "\"]}");
            UUID student = enroll(0);
            pass(student, prerequisite);

            assertEligible(student, target);
            passViaCrossUnitException(student, target);
            assertThat(completedNodes.findByStudentIdAndNodeId(student, UUID.fromString(target)).orElseThrow()
                    .isEnteredViaCrossUnitException()).isTrue();
            assertBlocked(student, sibling, GateReason.UNIT_PREREQUISITE_PENDING);
        }

        @Test
        void aNormallyPassedCrossUnitRuleNodeStillKeepsTheStudentInsideItsUnit() throws Exception {
            String requiredUnit = newSection("Requisito", 1);
            createNode(requiredUnit, true);
            String targetUnit = newSection("Bloqueada", 2);
            String completed = createNode(targetUnit, true);
            String sibling = createNode(targetUnit, true);
            String crossUnitLeaf = createNode(requiredUnit, true);
            flat(targetUnit, "AND", requiredUnit);
            nodeRule(completed, "{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + crossUnitLeaf + "\"]}");
            UUID student = enroll(0);
            pass(student, completed);

            assertEligible(student, sibling);
        }

        @Test
        void persistedExceptionMarkerSurvivesNodeRuleChange() throws Exception {
            String requiredUnit = newSection("Required", 1);
            String leaf = createNode(requiredUnit, true);
            String targetUnit = newSection("Target", 2);
            String target = createNode(targetUnit, true);
            String sibling = createNode(targetUnit, true);
            flat(targetUnit, "AND", requiredUnit);
            nodeRule(target, "{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + leaf + "\"]}");
            UUID student = enroll(0);
            passViaCrossUnitException(student, target);
            nodeRule(target, "{\"mode\":\"AND\",\"prerequisite_node_ids\":[]}");

            assertThat(completedNodes.findByStudentIdAndNodeId(student, UUID.fromString(target)).orElseThrow()
                    .isEnteredViaCrossUnitException()).isTrue();
            assertBlocked(student, sibling, GateReason.UNIT_PREREQUISITE_PENDING);
        }

        @Test
        void aCrossUnitLeafAlsoBypassesTheUnitXpRule() throws Exception {
            String prerequisiteUnit = newSection("Prerequisito", 1);
            String prerequisite = createNode(prerequisiteUnit, true);
            String targetUnit = newSection("XP bloqueado", 2);
            String target = createNode(targetUnit, true);
            rule(targetUnit, "{\"op\":\"AND\",\"min_xp\":100,\"operands\":[]}");
            nodeRule(target, "{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + prerequisite + "\"]}");
            UUID student = enroll(0);
            pass(student, prerequisite);

            assertEligible(student, target);
        }

        @Test
        void anUnpassedLeafKeepsTheUnitReasonButDoesNotQualifyAsSatisfied() throws Exception {
            String prerequisiteUnit = newSection("Prerequisito", 1);
            String prerequisite = createNode(prerequisiteUnit, true);
            String stillBlockedUnit = newSection("Aún requerida", 2);
            createNode(stillBlockedUnit, true);
            String targetUnit = newSection("Bloqueada", 2);
            String target = createNode(targetUnit, true);
            flat(targetUnit, "AND", prerequisiteUnit, stillBlockedUnit);
            nodeRule(target, "{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + prerequisite + "\"]}");

            UUID student = enroll(0);
            assertBlocked(student, target, GateReason.UNIT_PREREQUISITE_PENDING);
            assertThat(evaluator.missingOf(nodes.findById(UUID.fromString(target)).orElseThrow(), student,
                    NodeBlockReason.UNIT_PREREQUISITE_PENDING).orElseThrow().missingElements())
                    .containsExactlyInAnyOrder(UUID.fromString(prerequisiteUnit), UUID.fromString(stillBlockedUnit));

            String body = mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/progress")
                            .with(request -> {
                                request.addHeader("X-Principal-Type", "user");
                                request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
                                request.addHeader("X-User-Id", student.toString());
                                request.addHeader("X-User-Roles", "STUDENT");
                                return request;
                            }))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            @SuppressWarnings("unchecked")
            java.util.List<java.util.Map<String, Object>> found = JsonPath.read(body,
                    "$.data.nodes[?(@.node_id=='" + target + "')]");
            assertThat(found).hasSize(1);
            assertThat(found.getFirst()).containsEntry("block_reason", "unit_prerequisite_pending");
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> missing = (java.util.Map<String, Object>) found.getFirst().get("unit_missing");
            assertThat(missing.get("missing_elements")).as("unit prerequisite ids, not node prerequisite ids")
                    .isEqualTo(List.of(prerequisiteUnit, stillBlockedUnit));
        }

        @Test
        void aLeafInTheParentOrSiblingZoneIsNotCrossUnit() throws Exception {
            String requiredUnit = newSection("Otra unidad", 1);
            createNode(requiredUnit, true);
            String targetUnit = newSection("Unidad destino", 2);
            String parentLeaf = createNode(targetUnit, true);
            String siblingZone = newSubsection("Zona hermana", 1, targetUnit);
            String siblingLeaf = createNode(siblingZone, true);
            String targetZone = newSubsection("Zona destino", 2, targetUnit);
            String parentLeafTarget = createNode(targetZone, true);
            String siblingLeafTarget = createNode(targetZone, true);
            flat(targetUnit, "AND", requiredUnit);
            nodeRule(parentLeafTarget, "{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + parentLeaf + "\"]}");
            nodeRule(siblingLeafTarget, "{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + siblingLeaf + "\"]}");
            UUID student = enroll(0);

            assertBlocked(student, parentLeafTarget, GateReason.UNIT_PREREQUISITE_PENDING);
            assertBlocked(student, siblingLeafTarget, GateReason.UNIT_PREREQUISITE_PENDING);
        }

        @Test
        void anUnpassedCrossUnitLeafBlocksWithTheNodeReasonWhenTheUnitIsOpen() throws Exception {
            String prerequisiteUnit = newSection("Prerequisito", 1);
            String prerequisite = createNode(prerequisiteUnit, true);
            String targetUnit = newSection("Abierta", 2);
            String target = createNode(targetUnit, true);
            nodeRule(target, "{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + prerequisite + "\"]}");

            assertBlocked(enroll(0), target, GateReason.PREREQUISITE_PENDING);
        }

        @Test
        void twoNodeLeavesDoNotTriggerTheException() throws Exception {
            String firstUnit = newSection("Primera", 1);
            String first = createNode(firstUnit, true);
            createNode(firstUnit, true);
            String secondUnit = newSection("Segunda", 2);
            String second = createNode(secondUnit, true);
            String targetUnit = newSection("Tercera", 3);
            String target = createNode(targetUnit, true);
            flat(targetUnit, "AND", firstUnit);
            mvc.perform(json(patch(API + "/nodes/" + target + "/rules"),
                            "{\"rule\":{\"op\":\"OR\",\"operands\":[" + leaf(first) + "," + leaf(second) + "]}}"))
                    .andExpect(status().isOk());
            UUID student = enroll(0);
            pass(student, first);
            pass(student, second);

            assertBlocked(student, target, GateReason.UNIT_PREREQUISITE_PENDING);
        }

        @Test
        void aZoneNodeCanEnterPastItsBlockedParentWhenItsCrossUnitLeafIsPassed() throws Exception {
            String prerequisiteUnit = newSection("Prerequisito", 1);
            String prerequisite = createNode(prerequisiteUnit, true);
            createNode(prerequisiteUnit, true);
            String targetUnit = newSection("Unidad", 2);
            String required = createNode(targetUnit, true);
            String zone = newSubsection("Zona", 1, targetUnit);
            String target = createNode(zone, true);
            flat(targetUnit, "AND", prerequisiteUnit);
            nodeRule(target, "{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + prerequisite + "\"]}");
            UUID student = enroll(0);
            pass(student, prerequisite);

            assertBlocked(student, required, GateReason.UNIT_PREREQUISITE_PENDING);
            assertEligible(student, target);
        }

        @Test
        void aNodeWithItsOwnXpRuleDoesNotUseTheException() throws Exception {
            String prerequisiteUnit = newSection("Prerequisito", 1);
            String prerequisite = createNode(prerequisiteUnit, true);
            createNode(prerequisiteUnit, true);
            String targetUnit = newSection("Bloqueada", 2);
            String target = createNode(targetUnit, true);
            flat(targetUnit, "AND", prerequisiteUnit);
            nodeRule(target, "{\"rule\":{\"op\":\"AND\",\"min_xp\":10,\"operands\":["
                    + leaf(prerequisite) + "]}}");
            UUID student = enroll(0);
            pass(student, prerequisite);

            assertBlocked(student, target, GateReason.UNIT_PREREQUISITE_PENDING);
        }

        @Test
        void aRemovedLeafDoesNotUseTheException() throws Exception {
            String prerequisiteUnit = newSection("Prerequisito", 1);
            String prerequisite = createNode(prerequisiteUnit, true);
            String stillBlockedUnit = newSection("Aún requerida", 2);
            createNode(stillBlockedUnit, true);
            String targetUnit = newSection("Bloqueada", 2);
            String target = createNode(targetUnit, true);
            flat(targetUnit, "AND", prerequisiteUnit, stillBlockedUnit);
            nodeRule(target, "{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + prerequisite + "\"]}");
            mvc.perform(delete(API + "/nodes/" + prerequisite).with(professor())).andExpect(status().isNoContent());

            assertBlocked(enroll(0), target, GateReason.UNIT_PREREQUISITE_PENDING);
        }
    }

    @Nested
    @DisplayName("zonas que el alumno no recibe")
    class ZonesOutOfReach {

        @Test
        void aHiddenRequiredZoneDoesNotBlock() throws Exception {
            String first = newSection("Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            createNode(zone, true);
            String second = newSection("Unidad 2", 2);
            String target = createNode(second, true);
            flat(second, "AND", zone);
            UUID student = enroll(0);

            hide(zone);

            assertEligible(student, target);
        }

        @Test
        void aZoneOfAHiddenUnitDoesNotBlock() throws Exception {
            String first = newSection("Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            createNode(zone, true);
            String second = newSection("Unidad 2", 2);
            String target = createNode(second, true);
            flat(second, "AND", zone);
            UUID student = enroll(0);
            assertBlocked(student, target, GateReason.UNIT_PREREQUISITE_PENDING);

            hide(first);

            assertEligible(student, target);
        }

        @Test
        void aZoneOfAHiddenUnitLeavesTheRestOfTheGroupInForce() throws Exception {
            String first = newSection("Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            createNode(zone, true);
            String root = newSection("Unidad 0", 2);
            String rootNode = createNode(root, true);
            String second = newSection("Unidad 2", 3);
            String target = createNode(second, true);
            flat(second, "AND", zone, root);
            UUID student = enroll(0);
            hide(first);

            assertBlocked(student, target, GateReason.UNIT_PREREQUISITE_PENDING);

            pass(student, rootNode);
            assertEligible(student, target);
        }

        @Test
        void aRemovedRequiredZoneDoesNotBlock() throws Exception {
            String first = newSection("Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            createNode(zone, true);
            String second = newSection("Unidad 2", 2);
            String target = createNode(second, true);
            rule(second, "{\"op\":\"AND\",\"min_xp\":10,\"operands\":[" + leaf(zone) + "]}");
            UUID student = enroll(10);

            mvc.perform(delete(API + "/sections/" + zone).with(professor())).andExpect(status().isNoContent());

            assertEligible(student, target);
        }
    }

    private void assertBlocked(UUID student, String nodeId, GateReason reason) {
        GateEvaluation evaluation = gate.evaluate(course, UUID.fromString(nodeId), student);
        assertThat(evaluation.eligible()).as("habilitado %s", nodeId).isFalse();
        assertThat(evaluation.reason()).isEqualTo(reason);
    }

    private void assertEligible(UUID student, String nodeId) {
        GateEvaluation evaluation = gate.evaluate(course, UUID.fromString(nodeId), student);
        assertThat(evaluation.eligible()).as("motivo %s", evaluation.reason()).isTrue();
    }

    private UUID enroll(long xp) {
        UUID studentId = UUID.randomUUID();
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setTotalXp(xp);
        studentCourses.save(state);
        return studentId;
    }

    private void pass(UUID student, String nodeId) {
        completedNodes.save(CompletedNodeEntity.builder().studentId(student).nodeId(UUID.fromString(nodeId)).build());
    }

    private void passViaCrossUnitException(UUID student, String nodeId) {
        completedNodes.save(CompletedNodeEntity.builder().studentId(student).nodeId(UUID.fromString(nodeId))
                .enteredViaCrossUnitException(true).build());
    }

    private void hide(String sectionId) {
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                sections.findById(UUID.fromString(sectionId)).ifPresent(section -> section.setVisible(false)));
    }

    private void flat(String sectionId, String mode, String... required) throws Exception {
        mvc.perform(json(patch(API + "/sections/" + sectionId + "/rules"), "{\"mode\":\"" + mode
                        + "\",\"prerequisite_section_ids\":[\"" + String.join("\",\"", required) + "\"]}"))
                .andExpect(status().isOk());
    }

    private void rule(String sectionId, String tree) throws Exception {
        mvc.perform(json(patch(API + "/sections/" + sectionId + "/rules"), "{\"rule\":" + tree + "}"))
                .andExpect(status().isOk());
    }

    private void nodeRule(String nodeId, String rule) throws Exception {
        mvc.perform(json(patch(API + "/nodes/" + nodeId + "/rules"), rule)).andExpect(status().isOk());
    }

    private static String leaf(String elementId) {
        return "{\"element_id\":\"" + elementId + "\"}";
    }

    private String newSection(String name, int order) throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + order + "}");
    }

    private String newSubsection(String name, int order, String parentId) throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + order + ",\"parent_section_id\":\"" + parentId + "\"}");
    }

    private String createNode(String sectionId, boolean mandatory) throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":1,"
                        + "\"challenge_id\":\"" + UUID.randomUUID() + "\",\"mandatory\":" + mandatory
                        + ",\"lives_policy\":\"STANDARD\"}");
    }

    private String create(String url, String body) throws Exception {
        String response = mvc.perform(json(post(url), body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.with(professor()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private RequestPostProcessor professor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
