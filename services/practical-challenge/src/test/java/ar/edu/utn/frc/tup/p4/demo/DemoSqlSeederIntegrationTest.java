package ar.edu.utn.frc.tup.p4.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptService;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFixtures;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

/**
 * The demo with the SQL challenges on: one challenge of each kind and an attempt of the demo student that can be
 * opened, tried, answered and submitted, with no GitHub and no request header.
 */
@SpringBootTest(properties = {
        DemoMode.PROPERTY + "=true",
        "app.sql.enabled=true",
        // El demo se resuelve en el navegador: sin respuestas Git no se aprovisiona un workspace ni se usa la red.
        "app.sql.git-answers.enabled=false",
        "spring.jpa.open-in-view=false"
})
@AutoConfigureMockMvc
@org.springframework.context.annotation.Import(ar.edu.utn.frc.tup.p4.sql.application.LocalSqlFixtureConfiguration.class)
class DemoSqlSeederIntegrationTest {

    private static final String BASE = "/api/practical-challenge";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private AttemptJpaRepository attempts;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private AttemptService attemptService;

    @Test
    void seedsOneSqlChallengeOfEachKindWithAnOpenAttemptOfTheDemoStudent() throws Exception {
        assertThat(DemoSqlExercises.ALL).hasSize(3);
        List<String> kinds = new java.util.ArrayList<>();
        for (DemoSqlExercises.Exercise exercise : DemoSqlExercises.ALL) {
            assertThat(challenges.findById(exercise.challengeId())).as(exercise.directory()).isPresent();
            assertThat(attempts.findById(exercise.attemptId())).as(exercise.directory()).isPresent();
            JsonNode view = objectMapper.readTree(mockMvc.perform(get(BASE + "/attempts/" + exercise.attemptId()
                            + "/sql"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.title").value(exercise.title()))
                    .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                    .andReturn().getResponse().getContentAsString());
            kinds.add(view.get("kind").asText());
            assertThat(view.get("visible_tables")).as(exercise.directory()).isNotEmpty();
            assertThat(view.toString()).doesNotContain("hidden-1");
        }
        assertThat(kinds).containsExactlyInAnyOrder("QUERY", "DML", "DDL");
    }

    @Test
    void theDemoStudentSolvesEachExerciseThroughTheSqlFlow() throws Exception {
        for (DemoSqlExercises.Exercise exercise : DemoSqlExercises.ALL) {
            // A fresh attempt of the same challenge, so this test leaves the seeded ones open.
            String attemptId = java.util.UUID.randomUUID().toString();
            attemptService.start(AttemptCreateRequest.builder().attemptId(attemptId)
                    .practicalChallengeId(exercise.challengeId()).studentId(DemoMode.STUDENT_ID)
                    .courseCohortId(DemoMode.COHORT_ID).courseId(DemoMode.COURSE_ID).build(), DemoMode.STUDENT_ID);
            String attempt = BASE + "/attempts/" + attemptId;
            String reference = SqlFixtures.key(exercise.directory()).sql().reference();

            mockMvc.perform(post(attempt + "/sql/run").contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("sql", reference))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("OK"));
            mockMvc.perform(put(attempt + "/answer").contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("revision", 0, "sql", reference))))
                    .andExpect(status().isOk());
            mockMvc.perform(post(attempt + "/answer/submit"))
                    .andExpect(status().isOk());

            JsonNode result = objectMapper.readTree(mockMvc.perform(get(attempt + "/inline/result"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
            assertThat(result.get("status").asText()).as(exercise.directory()).isEqualTo("GRADED");
            assertThat(result.get("items")).as(exercise.directory()).isNotEmpty();
            result.get("items").forEach(item -> assertThat(item.get("correct").asBoolean()).isTrue());
        }
    }

    @Test
    void theSqlTechnologyIsAvailableInTheCatalog() throws Exception {
        mockMvc.perform(get(BASE + "/technology-catalog"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.technologies[?(@.language == 'SQL')].available").value(true))
                .andExpect(jsonPath("$.technologies[?(@.language == 'SQL')].display_name").value("SQL"))
                .andExpect(jsonPath("$.technologies[?(@.language == 'SQL')].evaluation.applicable_dimensions[0]")
                        .value("correctness"));
    }

    @Test
    void theSeederIsPartOfTheContext() {
        assertThat(context.getBeansOfType(DemoSqlSeeder.class)).hasSize(1);
    }
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private ar.edu.utn.frc.tup.p4.sql.application.SqlExecutionPort sqlExecution;

    @Autowired
    private ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptService inlineAttempts;

    @Test
    void unavailableOfficialExecutionKeepsSubmissionPendingWithoutLosingAutosave() throws Exception {
        var exercise = DemoSqlExercises.ALL.getFirst();
        for (boolean deadline : new boolean[] {false, true}) {
            String id = java.util.UUID.randomUUID().toString();
            attemptService.start(AttemptCreateRequest.builder().attemptId(id)
                    .practicalChallengeId(exercise.challengeId()).studentId(DemoMode.STUDENT_ID)
                    .courseCohortId(DemoMode.COHORT_ID).courseId(DemoMode.COURSE_ID).build(), DemoMode.STUDENT_ID);
            String reference = SqlFixtures.key(exercise.directory()).sql().reference();
            mockMvc.perform(put(BASE + "/attempts/" + id + "/answer").contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of("revision", 0, "sql", reference))))
                    .andExpect(status().isOk());
            org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.sql.application.SqlUnavailableException("remote unavailable"))
                    .when(sqlExecution).grade(org.mockito.ArgumentMatchers.startsWith(id + ":"),
                            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString());
            try (var identity = TestRequestIdentity.user(DemoMode.STUDENT_ID, "STUDENT",
                    java.util.UUID.fromString(DemoMode.ORGANIZATION_ID))) {
                if (deadline) {
                    assertThat(inlineAttempts.closeAtDeadline(id, java.time.Instant.now())).isTrue();
                } else {
                    assertThat(inlineAttempts.submit(id, DemoMode.STUDENT_ID).status())
                            .isEqualTo("PENDING_CORRECTION");
                }
                assertThat(inlineAttempts.result(id, DemoMode.STUDENT_ID).status())
                        .isEqualTo("PENDING_CORRECTION");
            }
            var preserved = attempts.findById(id).orElseThrow();
            assertThat(preserved.getStatus()).isEqualTo(ar.edu.utn.frc.tup.p4.enums.AttemptStatus.SUBMITTED);
            assertThat(preserved.getInlineQuality()).isNull();
            assertThat(preserved.getSubmissionDatetime()).isNotNull();
            assertThat(objectMapper.readTree(preserved.getAnswerJson()).path("sql").asText()).isEqualTo(reference);
            assertThat(preserved.currentAnswerRevision()).isEqualTo(1);
        }
    }}
