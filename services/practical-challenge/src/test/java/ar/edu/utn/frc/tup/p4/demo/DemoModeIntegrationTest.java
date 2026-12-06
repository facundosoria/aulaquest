package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.engine.dispatch.LocalSandboxDispatcher;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SandboxDispatcher;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResultListener;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.llm.kafka.LlmScoreListener;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventBusKafkaConfiguration;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;

import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs the whole demo flow with {@code app.demo.enabled=true}: no identity
 * header is ever sent, and the beans that would reach an external service
 * (Kafka, the real sandbox, GitHub, the LLM) are not the ones wired.
 */
@SpringBootTest(properties = {
        DemoMode.PROPERTY + "=true",
        "spring.jpa.open-in-view=false"
})
@AutoConfigureMockMvc
class DemoModeIntegrationTest {

    private static final String BASE = "/api/practical-challenge";

    private static final String SOLUTION = """
            import java.util.Arrays;
            import java.util.Scanner;

            public class Main {

                public static int sumaPares(int[] numeros) {
                    return Arrays.stream(numeros).filter(n -> n % 2 == 0).sum();
                }

                public static void main(String[] args) {
                    Scanner scanner = new Scanner(System.in);
                    String line = scanner.hasNextLine() ? scanner.nextLine().trim() : "";
                    int[] numeros = line.isEmpty()
                            ? new int[0]
                            : Arrays.stream(line.split("\\\\s+")).mapToInt(Integer::parseInt).toArray();
                    System.out.println(sumaPares(numeros));
                }
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private GitProviderFactory providerFactory;

    @Test
    void everyExternalCollaboratorIsReplacedByItsInternalDemoVersion() {
        assertThat(context.getBean(EventPublisher.class)).isInstanceOf(DemoEventPublisher.class);
        assertThat(context.getBean(TutorMessageClient.class)).isInstanceOf(DemoTutorMessageClient.class);
        assertThat(context.getBean(SandboxDispatcher.class)).isInstanceOf(LocalSandboxDispatcher.class);
        GitProviderPort provider = providerFactory.getProvider(GitProviderType.LOCAL);
        assertThat(provider).isInstanceOf(DemoGitProviderAdapter.class);
        assertThat(context.containsBean(PlatformEventBusKafkaConfiguration.TEMPLATE_BEAN_NAME)).isFalse();
        assertThat(context.getBeansOfType(SandboxResultListener.class)).isEmpty();
        assertThat(context.getBeansOfType(LlmScoreListener.class)).isEmpty();
    }

    @Test
    void exposesTheSeededSessionAndChallenge() throws Exception {
        mockMvc.perform(get(BASE + "/demo/session"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.student_id").value(DemoMode.STUDENT_ID))
                .andExpect(jsonPath("$.course_id").value(DemoMode.COURSE_ID))
                .andExpect(jsonPath("$.challenge_id").value(DemoMode.CHALLENGE_ID));

        mockMvc.perform(get(BASE + "/demo/challenge"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value(DemoMode.CHALLENGE_TITLE))
                .andExpect(jsonPath("$.statement").value(org.hamcrest.Matchers.containsString("sumaPares")))
                .andExpect(jsonPath("$.starter_files[0].path").value("template/starter/Main.java"))
                .andExpect(jsonPath("$.public_tests.length()").value(1))
                .andExpect(jsonPath("$.public_tests[0].id").value("SumaParesTest"));
    }

    @Test
    void allowsTheTauriOriginToCallTheDemoApi() throws Exception {
        mockMvc.perform(options(BASE + "/demo/challenge")
                        .header("Origin", "http://tauri.localhost")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://tauri.localhost"));
    }

    @Test
    void runsTheWholeFlowInternally() throws Exception {
        String attemptId = objectMapper.readTree(mockMvc.perform(post(BASE + "/demo/attempts"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("STARTED"))
                .andReturn().getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(get(BASE + "/attempts/" + attemptId + "/workspace/files"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.path == 'template/starter/Main.java')]").exists());

        mockMvc.perform(post(BASE + "/attempts/" + attemptId + "/tutor/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"¿Cómo sé si un número es par?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("resto")));

        mockMvc.perform(post(BASE + "/attempts/" + attemptId + "/submit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("files", java.util.List.of(
                                java.util.Map.of("path", "template/starter/Main.java", "content", SOLUTION))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(attemptId));

        JsonNode correction = objectMapper.readTree(mockMvc.perform(
                        get(BASE + "/attempts/" + attemptId + "/correction"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(correction.get("status").asText()).isNotEqualTo("PARTIAL_PENDING");
        assertThat(correction.get("verdict").asText()).isEqualTo("PASSED");
    }
}
