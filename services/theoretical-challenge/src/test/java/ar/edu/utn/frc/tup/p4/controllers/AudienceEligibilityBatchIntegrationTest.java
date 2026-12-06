package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.ChallengeAudienceRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.AudienceRuleKind;
import ar.edu.utn.frc.tup.p4.models.CohortGroup;
import ar.edu.utn.frc.tup.p4.models.CohortLookup;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.models.CohortRoster;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeAudienceRuleRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.AudienceFixtures.asUser;
import static ar.edu.utn.frc.tup.p4.support.AudienceFixtures.composeInCohort;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Elegibilidad en lote ({@code POST /contents/eligibility}) sobre H2, con Cursos de mentira. Reusa la misma
 * elegibilidad que el endpoint individual: el lote solo agrupa las consultas.
 */
@SpringBootTest
@Transactional
class AudienceEligibilityBatchIntegrationTest {

    private static final String ELIGIBILITY = "/api/theoretical-challenge/contents/eligibility";
    private static final Instant NOW = Instant.parse("2026-11-17T12:00:00Z");
    private static final UUID COHORT = UUID.fromString("ba7c0000-0000-4000-8000-0000000000c0");
    private static final UUID GROUP_A = UUID.fromString("ba7c0000-0000-4000-8000-00000000000a");
    private static final UUID STUDENT_A = UUID.fromString("ba7c0000-0000-4000-8000-000000000011");
    private static final UUID STUDENT_B = UUID.fromString("ba7c0000-0000-4000-8000-000000000012");
    private static final String TEACHER = "ba7c0000-0000-4000-8000-000000000021";

    @Autowired private WebApplicationContext context;
    @Autowired private ContentComposer composer;
    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private ChallengeAudienceRuleRepository rules;
    @MockitoBean private G02Port courses;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private MockMvc mvc;
    private Long bankVersionId;
    private UUID challengeA;
    private UUID challengeB;

    @BeforeEach
    void twoCohortChallenges() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(courses.lookup(any(), any(), any())).thenReturn(CohortLookup.missing());
        final UUID id = UUID.fromString(TEACHER);
        final CohortMembership membership = new CohortMembership(COHORT, CohortRole.PROFESSOR, true, true);
        when(courses.lookup(TestOrganizations.PRIMARY, COHORT, id)).thenReturn(CohortLookup.member(membership));
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, id)).thenReturn(Optional.of(membership));
        when(courses.rosterOf(eq(TestOrganizations.PRIMARY), eq(COHORT))).thenReturn(Optional.of(roster()));
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        item.addVersion("Java compila a bytecode", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW);
        bankVersionId = items.save(item).getLatestVersion().getId();
        challengeA = compose();
        challengeB = compose();
    }

    @Test
    @DisplayName("Lote: sin reglas, todos los desafios pedidos son elegibles, sin motivo")
    void withoutRulesEveryListedChallengeIsEligible() throws Exception {
        batch(STUDENT_B, challengeA, challengeB)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].challenge_id").value(challengeA.toString()))
                .andExpect(jsonPath("$.items[0].eligible").value(true))
                .andExpect(jsonPath("$.items[0].reason").value(nullValue()))
                .andExpect(jsonPath("$.items[1].eligible").value(true));
    }

    @Test
    @DisplayName("Lote: alumno dentro y fuera de la audiencia del mismo desafio, con el motivo en el fuera")
    void insideAndOutsideOfTheAudience() throws Exception {
        restrictToGroupA(challengeA);

        batch(STUDENT_A, challengeA).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].eligible").value(true));
        batch(STUDENT_B, challengeA).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].eligible").value(false))
                .andExpect(jsonPath("$.items[0].reason").value("NOT_IN_AUDIENCE"));
    }

    @Test
    @DisplayName("Lote: mezcla de desafios restringidos y para todos, cada uno con su respuesta")
    void mixOfRestrictedAndOpenChallenges() throws Exception {
        restrictToGroupA(challengeA);

        batch(STUDENT_B, challengeA, challengeB)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].challenge_id").value(challengeA.toString()))
                .andExpect(jsonPath("$.items[0].eligible").value(false))
                .andExpect(jsonPath("$.items[1].challenge_id").value(challengeB.toString()))
                .andExpect(jsonPath("$.items[1].eligible").value(true));
    }

    @Test
    @DisplayName("Lote: un id repetido aparece una sola vez")
    void duplicatedIdsAppearOnce() throws Exception {
        batch(STUDENT_A, challengeA, challengeA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    @DisplayName("Lote: un id inexistente responde eligible=false sin motivo, sin revelar si existe")
    void anUnknownChallengeIsNotEligibleWithoutReason() throws Exception {
        batch(STUDENT_A, UUID.randomUUID())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].eligible").value(false))
                .andExpect(jsonPath("$.items[0].reason").value(nullValue()));
    }

    @Test
    @DisplayName("Lote: mas de 100 desafios se rechaza con 400")
    void moreThanOneHundredChallengesIsRejected() throws Exception {
        final List<UUID> tooMany = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            tooMany.add(UUID.randomUUID());
        }
        mvc.perform(asUser(post(ELIGIBILITY), STUDENT_A.toString(), "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("challenge_ids", tooMany))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    private void restrictToGroupA(final UUID challenge) {
        rules.save(new ChallengeAudienceRuleEntity(challenge, AudienceRuleKind.GROUP, GROUP_A, TEACHER, NOW));
    }

    private ResultActions batch(final UUID student, final UUID... challenges) throws Exception {
        return mvc.perform(asUser(post(ELIGIBILITY), student.toString(), "STUDENT")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("challenge_ids", List.of(challenges)))));
    }

    /**
     * Compone un desafio nuevo de la cohorte, con la misma pregunta del banco.
     *
     * @return el id del desafio
     */
    private UUID compose() {
        final UUID challenge = UUID.randomUUID();
        composeInCohort(composer, contents, challenge, bankVersionId, TEACHER, COHORT);
        return challenge;
    }

    private static CohortRoster roster() {
        return new CohortRoster(List.of(new CohortGroup(GROUP_A, "Grupo A")),
                Map.of(STUDENT_A, Set.of(GROUP_A), STUDENT_B, Set.of()));
    }

}
