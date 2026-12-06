package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-58.2 (HU-58 CA6, fase 2): reglas entre subsecciones en el editor.
 * {@code PATCH /sections/{id}/rules} acepta zonas como hoja (también de otra
 * unidad, S6), rechaza que una zona exija a su unidad o la unidad a su zona,
 * y el detector de ciclos suma la contención padre-hija. Las lecturas del
 * editor traen la regla de cada zona. Contra H2 con el editor real.
 */
@SpringBootTest
@DisplayName("Reglas entre subsecciones")
class SubsectionRulesTest {

    private static final String API = "/api/roadmap";

    private static final String CYCLE = "ROADMAP_SECTION_PREREQUISITE_CYCLE";

    private static final String CONTAINMENT = "ROADMAP_SECTION_PREREQUISITE_CONTAINMENT";

    private static final String INVALID = "ROADMAP_SECTION_PREREQUISITE_INVALID";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SectionPrerequisiteRepository prerequisites;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private RuleTreeStore trees;

    @Autowired
    private PlatformTransactionManager transactions;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(ownership.isInOrganization(any(UUID.class), eq(TestOrganization.ID))).thenReturn(true);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
    }

    @Nested
    @DisplayName("zonas como requisito")
    class ZonesAsLeaves {

        @Test
        void aUnitCanRequireAZoneOfAnotherUnit() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            String second = newSection(course, "Unidad 2", 2);

            mvc.perform(flat(second, "AND", zone))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.mode").value("AND"))
                    .andExpect(jsonPath("$.data.prerequisite_section_ids[0]").value(zone));

            assertThat(activeRequirements(second)).containsExactly(UUID.fromString(zone));
        }

        @Test
        void aZoneCanRequireAZoneOfAnotherUnit() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String required = newSubsection("1.1", 1, first);
            String second = newSection(course, "Unidad 2", 2);
            String zone = newSubsection("2.1", 1, second);

            mvc.perform(flat(zone, "AND", required)).andExpect(status().isOk());

            assertThat(activeRequirements(zone)).containsExactly(UUID.fromString(required));
        }

        @Test
        void aZoneCanRequireAnotherRootUnit() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String second = newSection(course, "Unidad 2", 2);
            String zone = newSubsection("2.1", 1, second);

            mvc.perform(flat(zone, "OR", first)).andExpect(status().isOk());

            assertThat(activeRequirements(zone)).containsExactly(UUID.fromString(first));
        }

        @Test
        void aZoneCanRequireItsSister() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            String zoneA = newSubsection("1.1", 1, unit);
            String zoneB = newSubsection("1.2", 2, unit);

            mvc.perform(flat(zoneB, "AND", zoneA)).andExpect(status().isOk());

            assertThat(activeRequirements(zoneB)).containsExactly(UUID.fromString(zoneA));
        }

        @Test
        void aTreeMixesZonesOfSeveralUnitsAndRootsInGroups() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zoneA = newSubsection("1.1", 1, first);
            String second = newSection(course, "Unidad 2", 2);
            String zoneB = newSubsection("2.1", 1, second);
            String third = newSection(course, "Unidad 3", 3);
            String tree = "{\"op\":\"AND\",\"min_xp\":100,\"operands\":[" + leaf(first)
                    + ",{\"op\":\"OR\",\"operands\":[" + leaf(zoneA) + "," + leaf(zoneB) + "]}]}";

            mvc.perform(rule(third, tree))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.rule.min_xp").value(100))
                    .andExpect(jsonPath("$.data.rule.operands[1].operands[0].element_id").value(zoneA))
                    .andExpect(jsonPath("$.data.rule.operands[1].operands[1].element_id").value(zoneB));

            assertThat(activeRequirements(third)).containsExactlyInAnyOrder(
                    UUID.fromString(first), UUID.fromString(zoneA), UUID.fromString(zoneB));
            assertThat(storedTree(third)).isPresent();
        }

        @Test
        void rejectsARemovedZoneAsRequirement() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("1.1", 1, first);
            String second = newSection(course, "Unidad 2", 2);
            mvc.perform(delete(API + "/sections/" + zone).with(professor())).andExpect(status().isNoContent());

            expectError(flat(second, "AND", zone), 400, INVALID)
                    .andExpect(jsonPath("$.params.sectionId").value(second))
                    .andExpect(jsonPath("$.params.prerequisiteId").value(zone));

            assertThat(activeRequirements(second)).isEmpty();
        }

        @Test
        void rejectsARemovedZoneHiddenInsideAGroup() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("1.1", 1, first);
            String second = newSection(course, "Unidad 2", 2);
            mvc.perform(delete(API + "/sections/" + zone).with(professor())).andExpect(status().isNoContent());

            expectError(rule(second, "{\"op\":\"AND\",\"operands\":[" + leaf(first)
                    + ",{\"op\":\"OR\",\"operands\":[" + leaf(zone) + "]}]}"), 400, INVALID);

            assertThat(activeRequirements(second)).isEmpty();
        }

        @Test
        void rejectsAZoneOfAnotherCourse() throws Exception {
            UUID otherCourse = UUID.randomUUID();
            String foreignUnit = newSection(otherCourse, "Ajena", 1);
            String foreignZone = create(API + "/courses/" + otherCourse + "/sections",
                    subsectionBody("Zona ajena", 1, foreignUnit));
            String mine = newSection(course, "Unidad 1", 1);

            expectError(flat(mine, "AND", foreignZone), 400, INVALID);

            assertThat(activeRequirements(mine)).isEmpty();
        }

        @Test
        void aZoneCannotRequireItself() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("1.1", 1, unit);

            expectError(flat(zone, "AND", zone), 400, INVALID);
        }
    }

    @Nested
    @DisplayName("una zona y su unidad no se exigen")
    class Containment {

        @Test
        void aZoneCannotRequireItsOwnUnit() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("1.1", 1, unit);

            expectError(flat(zone, "AND", unit), 409, CONTAINMENT)
                    .andExpect(jsonPath("$.params.sectionId").value(zone))
                    .andExpect(jsonPath("$.params.prerequisiteId").value(unit));

            assertThat(activeRequirements(zone)).isEmpty();
        }

        @Test
        void aUnitCannotRequireOneOfItsZones() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            newSubsection("1.1", 1, unit);
            String zone = newSubsection("1.2", 2, unit);

            expectError(flat(unit, "OR", zone), 409, CONTAINMENT)
                    .andExpect(jsonPath("$.params.sectionId").value(unit))
                    .andExpect(jsonPath("$.params.prerequisiteId").value(zone));

            assertThat(activeRequirements(unit)).isEmpty();
        }

        @Test
        void theParentInsideANestedGroupIsAlsoRejected() throws Exception {
            String other = newSection(course, "Unidad 0", 1);
            String unit = newSection(course, "Unidad 1", 2);
            String zone = newSubsection("1.1", 1, unit);

            expectError(rule(zone, "{\"op\":\"OR\",\"operands\":[" + leaf(other)
                    + ",{\"op\":\"AND\",\"operands\":[" + leaf(unit) + "]}]}"), 409, CONTAINMENT);

            assertThat(activeRequirements(zone)).isEmpty();
            assertThat(storedTree(zone)).isEmpty();
        }

        @Test
        void theZoneInsideAGroupWithXpIsAlsoRejected() throws Exception {
            String other = newSection(course, "Unidad 0", 1);
            String unit = newSection(course, "Unidad 1", 2);
            String zone = newSubsection("1.1", 1, unit);

            expectError(rule(unit, "{\"op\":\"AND\",\"operands\":[" + leaf(other)
                    + ",{\"op\":\"OR\",\"min_xp\":50,\"operands\":[" + leaf(zone) + "]}]}"), 409, CONTAINMENT);

            assertThat(activeRequirements(unit)).isEmpty();
            assertThat(storedTree(unit)).isEmpty();
        }

        @Test
        void aRejectedEditKeepsTheRuleTheZoneAlreadyHad() throws Exception {
            String other = newSection(course, "Unidad 0", 1);
            String unit = newSection(course, "Unidad 1", 2);
            String zone = newSubsection("1.1", 1, unit);
            mvc.perform(flat(zone, "AND", other)).andExpect(status().isOk());

            expectError(flat(zone, "OR", other, unit), 409, CONTAINMENT);

            assertThat(activeRequirements(zone)).containsExactly(UUID.fromString(other));
            assertThat(modeOf(zone)).isEqualTo(PrerequisiteMode.AND);
        }

        @Test
        void theUnitOfAnotherZoneIsNotContainment() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String second = newSection(course, "Unidad 2", 2);
            String zone = newSubsection("2.1", 1, second);
            String foreignZone = newSubsection("1.1", 1, first);

            mvc.perform(flat(zone, "AND", first)).andExpect(status().isOk());
            mvc.perform(flat(second, "AND", foreignZone)).andExpect(status().isOk());
        }

        @Test
        void aRemovedZoneNoLongerBindsItsParent() throws Exception {
            String other = newSection(course, "Unidad 0", 1);
            String unit = newSection(course, "Unidad 1", 2);
            String zone = newSubsection("1.1", 1, unit);
            mvc.perform(delete(API + "/sections/" + zone).with(professor())).andExpect(status().isNoContent());

            mvc.perform(flat(unit, "AND", other)).andExpect(status().isOk());
            expectError(flat(unit, "AND", zone), 400, INVALID);
        }
    }

    @Nested
    @DisplayName("ciclos con la contención")
    class Cycles {

        @Test
        void aZoneCannotRequireAUnitThatAlreadyRequiresItsParent() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            String second = newSection(course, "Unidad 2", 2);
            mvc.perform(flat(second, "AND", first)).andExpect(status().isOk());

            expectError(flat(zone, "AND", second), 409, CYCLE)
                    .andExpect(jsonPath("$.params.sectionId").value(zone))
                    .andExpect(jsonPath("$.params.prerequisiteId").value(second));

            assertThat(activeRequirements(zone)).isEmpty();
        }

        @Test
        void theSameCycleIsCaughtInTheOtherOrder() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            String second = newSection(course, "Unidad 2", 2);
            mvc.perform(flat(zone, "AND", second)).andExpect(status().isOk());

            expectError(flat(second, "AND", first), 409, CYCLE);

            assertThat(activeRequirements(second)).isEmpty();
        }

        @Test
        void aUnitCannotRequireAZoneWhoseParentAlreadyRequiresIt() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("1.1", 1, first);
            String second = newSection(course, "Unidad 2", 2);
            mvc.perform(flat(first, "AND", second)).andExpect(status().isOk());

            // Entrar a 1.1 exige entrar a la Unidad 1, que exige completar la 2.
            expectError(flat(second, "AND", zone), 409, CYCLE);
        }

        @Test
        void sistersThatRequireEachOtherCloseACycle() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            String zoneA = newSubsection("1.1", 1, unit);
            String zoneB = newSubsection("1.2", 2, unit);
            mvc.perform(flat(zoneB, "AND", zoneA)).andExpect(status().isOk());

            expectError(flat(zoneA, "AND", zoneB), 409, CYCLE);
        }

        @Test
        void aChainOfSistersIsNotACycle() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            String zoneA = newSubsection("1.1", 1, unit);
            String zoneB = newSubsection("1.2", 2, unit);
            String zoneC = newSubsection("1.3", 3, unit);

            mvc.perform(flat(zoneB, "AND", zoneA)).andExpect(status().isOk());
            mvc.perform(flat(zoneC, "AND", zoneB)).andExpect(status().isOk());
            mvc.perform(flat(zoneC, "AND", zoneA, zoneB)).andExpect(status().isOk());
        }

        @Test
        void aZoneMayRequireAUnitThatRequiresASisterZone() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zoneA = newSubsection("1.1", 1, first);
            String zoneB = newSubsection("1.2", 2, first);
            String second = newSection(course, "Unidad 2", 2);
            mvc.perform(flat(second, "AND", zoneA)).andExpect(status().isOk());

            // 1.2 espera a la Unidad 2, que espera a 1.1: nadie espera a 1.2.
            mvc.perform(flat(zoneB, "AND", second)).andExpect(status().isOk());
        }

        @Test
        void crossedZonesOfTwoUnitsCloseACycleThroughTheirParents() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zoneA = newSubsection("1.1", 1, first);
            String second = newSection(course, "Unidad 2", 2);
            String zoneB = newSubsection("2.1", 1, second);
            mvc.perform(flat(zoneA, "AND", zoneB)).andExpect(status().isOk());

            // Completar la Unidad 1 pide 1.1, que pide 2.1, que pide entrar a la 2.
            expectError(flat(second, "AND", first), 409, CYCLE);
        }

        @Test
        void zonesOfTwoUnitsCanRequireEachOtherWhileTheUnitsAreFree() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zoneA = newSubsection("1.1", 1, first);
            String zoneA2 = newSubsection("1.2", 2, first);
            String second = newSection(course, "Unidad 2", 2);
            String zoneB = newSubsection("2.1", 1, second);
            String zoneB2 = newSubsection("2.2", 2, second);

            mvc.perform(flat(zoneB, "AND", zoneA)).andExpect(status().isOk());
            mvc.perform(flat(zoneA2, "AND", zoneB2)).andExpect(status().isOk());
        }

        @Test
        void theCycleIsCaughtInsideAnOrGroup() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            String second = newSection(course, "Unidad 2", 2);
            String third = newSection(course, "Unidad 3", 3);
            mvc.perform(flat(second, "AND", first)).andExpect(status().isOk());

            expectError(rule(zone, "{\"op\":\"OR\",\"operands\":[" + leaf(third)
                    + ",{\"op\":\"AND\",\"min_xp\":10,\"operands\":[" + leaf(second) + "]}]}"), 409, CYCLE);

            assertThat(storedTree(zone)).isEmpty();
        }

        @Test
        void changingOnlyTheModeStillFindsTheCycle() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            String second = newSection(course, "Unidad 2", 2);
            String third = newSection(course, "Unidad 3", 3);
            mvc.perform(flat(second, "AND", first, third)).andExpect(status().isOk());
            mvc.perform(flat(zone, "AND", third)).andExpect(status().isOk());

            mvc.perform(flat(zone, "OR", third)).andExpect(status().isOk());
            expectError(flat(zone, "OR", third, second), 409, CYCLE);

            assertThat(modeOf(zone)).isEqualTo(PrerequisiteMode.OR);
            assertThat(activeRequirements(zone)).containsExactly(UUID.fromString(third));
        }

        @Test
        void appendingOneLeafToAStoredTreeStillFindsTheCycle() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("1.2", 2, first);
            String second = newSection(course, "Unidad 2", 2);
            String third = newSection(course, "Unidad 3", 3);
            mvc.perform(flat(second, "AND", first)).andExpect(status().isOk());
            String stored = "{\"op\":\"AND\",\"min_xp\":20,\"operands\":[" + leaf(third) + "]}";
            mvc.perform(rule(zone, stored)).andExpect(status().isOk());

            expectError(rule(zone, "{\"op\":\"AND\",\"min_xp\":20,\"operands\":[" + leaf(third) + ","
                    + leaf(second) + "]}"), 409, CYCLE);

            RuleGroup kept = storedTree(zone).orElseThrow();
            assertThat(kept.leaves()).containsExactly(UUID.fromString(third));
            assertThat(kept.minXp()).isEqualTo(20L);
        }

        @Test
        void aLongerChainThroughSeveralUnitsIsCaught() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("1.3", 3, first);
            String second = newSection(course, "Unidad 2", 2);
            String third = newSection(course, "Unidad 3", 3);
            mvc.perform(flat(second, "AND", first)).andExpect(status().isOk());
            mvc.perform(flat(third, "AND", second)).andExpect(status().isOk());

            expectError(flat(zone, "AND", third), 409, CYCLE);
        }
    }

    @Nested
    @DisplayName("lecturas del editor")
    class Reads {

        @Test
        void theRoadmapBringsTheRuleOfEachZoneInsideItsParent() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zoneA = newSubsection("1.1", 1, first);
            String zoneB = newSubsection("1.2", 2, first);
            String second = newSection(course, "Unidad 2", 2);
            String zoneC = newSubsection("2.1", 1, second);
            mvc.perform(flat(zoneB, "OR", zoneA)).andExpect(status().isOk());
            mvc.perform(rule(zoneC, "{\"op\":\"AND\",\"min_xp\":40,\"operands\":[" + leaf(zoneB) + "]}"))
                    .andExpect(status().isOk());

            roadmap()
                    .andExpect(jsonPath("$.data.sections", hasSize(2)))
                    .andExpect(jsonPath("$.data.sections[0].subsections[1].id").value(zoneB))
                    .andExpect(jsonPath("$.data.sections[0].subsections[1].prerequisite_mode").value("OR"))
                    .andExpect(jsonPath("$.data.sections[0].subsections[1].prerequisite_section_ids[0]")
                            .value(zoneA))
                    .andExpect(jsonPath("$.data.sections[0].subsections[1].rule.operands[0].element_id")
                            .value(zoneA))
                    .andExpect(jsonPath("$.data.sections[0].subsections[0].rule").doesNotExist())
                    .andExpect(jsonPath("$.data.sections[1].subsections[0].rule.min_xp").value(40))
                    .andExpect(jsonPath("$.data.sections[1].subsections[0].rule.operands[0].element_id")
                            .value(zoneB))
                    .andExpect(jsonPath("$.data.sections[1].rule").doesNotExist());
        }

        @Test
        void theEditedUnitAnswersWithTheRulesOfItsZones() throws Exception {
            String other = newSection(course, "Unidad 0", 1);
            String unit = newSection(course, "Unidad 1", 2);
            String zone = newSubsection("1.1", 1, unit);
            mvc.perform(flat(zone, "AND", other)).andExpect(status().isOk());

            mvc.perform(json(patch(API + "/sections/" + unit), "{\"name\":\"Unidad renombrada\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.subsections[0].id").value(zone))
                    .andExpect(jsonPath("$.data.subsections[0].prerequisite_section_ids[0]").value(other))
                    .andExpect(jsonPath("$.data.subsections[0].rule.operands[0].element_id").value(other));
        }

        @Test
        void aLeafToARemovedZoneIsPrunedFromTheStoredTree() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zoneA = newSubsection("1.1", 1, first);
            String zoneB = newSubsection("1.2", 2, first);
            String second = newSection(course, "Unidad 2", 2);
            mvc.perform(rule(second, "{\"op\":\"AND\",\"min_xp\":30,\"operands\":[" + leaf(zoneA) + ","
                    + leaf(zoneB) + "]}")).andExpect(status().isOk());

            mvc.perform(delete(API + "/sections/" + zoneA).with(professor())).andExpect(status().isNoContent());

            roadmap()
                    .andExpect(jsonPath("$.data.sections[1].rule.operands", hasSize(1)))
                    .andExpect(jsonPath("$.data.sections[1].rule.operands[0].element_id").value(zoneB))
                    .andExpect(jsonPath("$.data.sections[1].prerequisite_section_ids", hasSize(1)))
                    .andExpect(jsonPath("$.data.sections[1].prerequisite_section_ids[0]").value(zoneB));
        }

        @Test
        void aRuleThatOnlyRequiredARemovedZoneIsNoLongerRead() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("1.1", 1, first);
            String second = newSection(course, "Unidad 2", 2);
            mvc.perform(flat(second, "AND", zone)).andExpect(status().isOk());

            mvc.perform(delete(API + "/sections/" + zone).with(professor())).andExpect(status().isNoContent());

            roadmap()
                    .andExpect(jsonPath("$.data.sections[1].prerequisite_section_ids").isEmpty())
                    .andExpect(jsonPath("$.data.sections[1].rule").doesNotExist());
        }

        @Test
        void theTeacherStillSeesALeafToAHiddenZoneLikeOneToAHiddenUnit() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("1.1", 1, first);
            String hiddenUnit = newSection(course, "Unidad oculta", 2);
            String second = newSection(course, "Unidad 2", 3);
            mvc.perform(flat(second, "AND", zone, hiddenUnit)).andExpect(status().isOk());

            hide(zone);
            hide(hiddenUnit);

            roadmap()
                    .andExpect(jsonPath("$.data.sections[2].rule.operands", hasSize(2)))
                    .andExpect(jsonPath("$.data.sections[2].prerequisite_section_ids", hasSize(2)));
        }
    }

    private Set<UUID> activeRequirements(String sectionId) {
        return prerequisites.findBySectionId(UUID.fromString(sectionId)).stream()
                .map(SectionPrerequisiteEntity::getPrerequisiteSectionId)
                .collect(Collectors.toSet());
    }

    private PrerequisiteMode modeOf(String sectionId) {
        return sections.findById(UUID.fromString(sectionId)).orElseThrow().getPrerequisiteMode();
    }

    private Optional<RuleGroup> storedTree(String sectionId) {
        return trees.find(UUID.fromString(sectionId), RuleOwnerType.SECTION);
    }

    @Test
    @DisplayName("el orden de zonas solo afecta hermanas del mismo padre")
    void subsectionOrderIsScopedToSiblings() throws Exception {
        String first = newSection(course, "Primera", 1);
        String second = newSection(course, "Segunda", 2);
        String a = newSubsection("Zona A", 1, first);
        String b = newSubsection("Zona B", 2, first);
        String other = newSubsection("Zona ajena", 1, second);
        mvc.perform(json(patch(API + "/sections/" + b), "{\"sort_order\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.parent_section_id").value(first))
                .andExpect(jsonPath("$.data.sort_order").value(1));
        roadmap().andExpect(jsonPath("$.data.sections[0].subsections[0].id").value(b))
                .andExpect(jsonPath("$.data.sections[0].subsections[1].id").value(a))
                .andExpect(jsonPath("$.data.sections[1].subsections[0].id").value(other))
                .andExpect(jsonPath("$.data.sections[1].subsections[0].sort_order").value(1));
    }

    private void hide(String sectionId) {
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                sections.findById(UUID.fromString(sectionId)).ifPresent(section -> section.setVisible(false)));
    }

    private ResultActions roadmap() throws Exception {
        return mvc.perform(get(API + "/courses/" + course).with(professor())).andExpect(status().isOk());
    }

    private ResultActions expectError(MockHttpServletRequestBuilder request, int status, String code)
            throws Exception {
        return mvc.perform(request)
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    private MockHttpServletRequestBuilder flat(String sectionId, String mode, String... required) {
        String ids = required.length == 0 ? "" : "\"" + String.join("\",\"", required) + "\"";
        return json(patch(API + "/sections/" + sectionId + "/rules"),
                "{\"mode\":\"" + mode + "\",\"prerequisite_section_ids\":[" + ids + "]}");
    }

    private MockHttpServletRequestBuilder rule(String sectionId, String tree) {
        return json(patch(API + "/sections/" + sectionId + "/rules"), "{\"rule\":" + tree + "}");
    }

    private static String leaf(String elementId) {
        return "{\"element_id\":\"" + elementId + "\"}";
    }

    private String newSection(UUID courseId, String name, int order) throws Exception {
        return create(API + "/courses/" + courseId + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + order + "}");
    }

    private String newSubsection(String name, int order, String parentId) throws Exception {
        return create(API + "/courses/" + course + "/sections", subsectionBody(name, order, parentId));
    }

    private static String subsectionBody(String name, int order, String parentId) {
        return "{\"name\":\"" + name + "\",\"sort_order\":" + order + ",\"parent_section_id\":\"" + parentId + "\"}";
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
