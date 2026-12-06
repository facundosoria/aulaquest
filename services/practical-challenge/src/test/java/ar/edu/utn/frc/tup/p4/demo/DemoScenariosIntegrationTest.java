package ar.edu.utn.frc.tup.p4.demo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs each ready-made demo solution through the whole flow (attempt, submit,
 * local runner, correction) and checks the feedback it ends up with, from the
 * HTTP answer the front reads.
 */
@SpringBootTest(properties = {
        DemoMode.PROPERTY + "=true",
        "spring.jpa.open-in-view=false"
})
@AutoConfigureMockMvc
class DemoScenariosIntegrationTest {

    private static final String BASE = "/api/practical-challenge";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper json;

    @Test
    void listsTheScenariosWithTheFilesToSubmit() throws Exception {
        mockMvc.perform(get(BASE + "/demo/scenarios"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].id").value("clean"))
                .andExpect(jsonPath("$[0].files[0].path").value("template/starter/Main.java"));
    }

    @Test
    void anUnknownScenarioIsNotFound() throws Exception {
        mockMvc.perform(post(BASE + "/demo/scenarios/nope/run")).andExpect(status().isNotFound());
    }

    @Test
    void aCleanSolutionPassesEveryCaseWithNoFindings() throws Exception {
        JsonNode correction = run("clean");

        assertThat(correction.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(correction.get("verdict").asText()).isEqualTo("PASSED");
        // PERFORMANCE depends on real wall-clock times (a slow machine can lose points there), so
        // this test only asserts what is deterministic: the cases and the absence of code findings.
        assertThat(categories(correction)).filteredOn(category -> !"PERFORMANCE".equals(category))
                .containsExactly("ALL_CASES_PASSED");
        assertThat(correction.get("feedback").get(0).asText()).isEqualTo("¡Pasaste los 4 casos de prueba!");
    }

    @Test
    void aTangledSolutionGetsStaticFindingsWithLineAndMethod() throws Exception {
        JsonNode correction = run("static-findings");

        assertThat(correction.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(categories(correction)).contains("NESTING", "CYCLOMATIC", "TRIPLE_LOOP", "NAMING",
                "NAME_NOT_DESCRIPTIVE");
        for (JsonNode item : correction.get("feedback_items")) {
            if ("STATIC".equals(item.get("source").asText())) {
                assertThat(item.get("method").asText()).isEqualTo("sumaPares");
                assertThat(item.get("line").asInt()).isPositive();
                assertThat(item.get("file").asText()).isEqualTo("Main.java");
            }
        }
        JsonNode complexity = dimension(correction, "COMPLEXITY");
        assertThat(complexity.get("evidence").get("issues").size()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void aSolutionThatDoesNotCompileGetsTheCompilerErrorsWithPosition() throws Exception {
        JsonNode correction = run("no-compile");

        assertThat(correction.get("status").asText()).isEqualTo("NO_COMPILE");
        List<String> messages = new ArrayList<>();
        correction.get("feedback_items").forEach(item -> {
            if ("COMPILE".equals(item.get("source").asText())) {
                assertThat(item.get("file").asText()).isEqualTo("Main.java");
                assertThat(item.get("line").asInt()).isPositive();
                assertThat(item.get("column").asInt()).isPositive();
                messages.add(item.get("message").asText());
            }
        });
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0)).contains("tipos incompatibles: int no se puede convertir a String");
        assertThat(messages.get(1)).contains("no se encuentra la variable 'total'");
    }

    @Test
    void aSolutionThatCrashesOnAnEmptyListNamesTheCaseAndTheLine() throws Exception {
        JsonNode correction = run("runtime-error");

        assertThat(correction.get("status").asText()).isEqualTo("COMPLETED");
        JsonNode crash = item(correction, "RUNTIME_EXCEPTION");
        assertThat(crash.get("method").asText()).isEqualTo("sumaPares");
        assertThat(crash.get("file").asText()).isEqualTo("Main.java");
        assertThat(crash.get("line").asInt()).isEqualTo(7);
        assertThat(crash.get("case_name").asText()).isEqualTo("listaVacia");
        assertThat(crash.get("message").asText()).startsWith("Main.java: En el método sumaPares(), línea 7: "
                + "Se observó ArrayIndexOutOfBoundsException al ejecutar los casos reportados: listaVacia");
        assertThat(crash.get("message_key").asText()).isEqualTo("feedback.runtime.observedException");
    }

    @Test
    void aSolutionThatFailsACaseGetsItsNameAndNothingElse() throws Exception {
        String body = runRaw("failed-cases");
        JsonNode correction = json.readTree(body);

        assertThat(correction.get("status").asText()).isEqualTo("COMPLETED");
        JsonNode failed = item(correction, "CASE_FAILED");
        assertThat(failed.get("case_name").asText()).isEqualTo("negativos");
        assertThat(failed.get("message").asText()).isEqualTo("No pasó el caso «negativos».");
        assertThat(failed.has("line")).isFalse();
        assertThat(body).doesNotContain("expectedOutput").doesNotContain("expected");
        JsonNode correctness = dimension(correction, "CORRECTNESS");
        assertThat(correctness.get("evidence").get("failed_cases").get(0).asText())
                .isEqualTo("negativos");
        assertThat(correctness.get("evidence").get("tests_passed").asInt()).isEqualTo(3);
    }

    private JsonNode run(String scenario) throws Exception {
        return json.readTree(runRaw(scenario));
    }

    private String runRaw(String scenario) throws Exception {
        JsonNode started = json.readTree(mockMvc.perform(post(BASE + "/demo/scenarios/" + scenario + "/run"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
        return mockMvc.perform(get(started.get("correction_path").asText()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private List<String> categories(JsonNode correction) {
        List<String> categories = new ArrayList<>();
        correction.get("feedback_items").forEach(item -> categories.add(item.get("category").asText()));
        return categories;
    }

    private JsonNode item(JsonNode correction, String category) {
        for (JsonNode item : correction.get("feedback_items")) {
            if (category.equals(item.get("category").asText())) {
                return item;
            }
        }
        throw new AssertionError("no " + category + " in " + correction.get("feedback_items"));
    }

    private JsonNode dimension(JsonNode correction, String name) {
        for (JsonNode dimension : correction.get("dimensions")) {
            if (name.equals(dimension.get("dimension").asText())) {
                return dimension;
            }
        }
        throw new AssertionError("no dimension " + name);
    }
}
